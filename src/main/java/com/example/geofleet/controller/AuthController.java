package com.example.geofleet.controller;

import com.example.geofleet.dtos.OtpVerifyRequestDto;
import com.example.geofleet.dtos.RegisterRequestDto;
import com.example.geofleet.entities.UserEntity;
import com.example.geofleet.enums.Role;
import com.example.geofleet.exception.InvalidOtpException;
import com.example.geofleet.repository.UserRepository;
import com.example.geofleet.security.CustomUserDetails;
import com.example.geofleet.service.AuthService;
import com.example.geofleet.service.OtpService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Optional;

@Slf4j
@Controller
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final OtpService otpService;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @GetMapping("/")
    public String home(@AuthenticationPrincipal CustomUserDetails currentUser) {
        if (currentUser != null) {
            return "redirect:" + currentUser.getRole().getDefaultDashboardUrl();
        }
        return "redirect:/login";
    }

    @GetMapping("/dashboard")
    public String dashboard(@AuthenticationPrincipal CustomUserDetails currentUser) {
        if (currentUser == null) {
            return "redirect:/login";
        }
        return "redirect:" + currentUser.getRole().getDefaultDashboardUrl();
    }

    @GetMapping("/login")
    public String loginPage(@AuthenticationPrincipal CustomUserDetails currentUser) {
        if (currentUser != null) {
            return "redirect:" + currentUser.getRole().getDefaultDashboardUrl();
        }
        return "auth/login";
    }

    @GetMapping("/register")
    public String registerPage(Model model) {
        if (!model.containsAttribute("registerRequest")) {
            model.addAttribute("registerRequest", new RegisterRequestDto());
        }
        model.addAttribute("roles", List.of(Role.ROLE_CUSTOMER, Role.ROLE_RESTAURANT, Role.ROLE_RIDER));
        return "auth/register";
    }

    @PostMapping("/register")
    public String handleRegister(@Valid @ModelAttribute("registerRequest") RegisterRequestDto request,
                                 BindingResult bindingResult,
                                 Model model,
                                 RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            model.addAttribute("roles", List.of(Role.ROLE_CUSTOMER, Role.ROLE_RESTAURANT, Role.ROLE_RIDER));
            return "auth/register";
        }

        try {
            String mockOtp = authService.registerUser(request);
            redirectAttributes.addAttribute("email", request.getEmail().trim().toLowerCase());
            if (mockOtp != null) {
                redirectAttributes.addFlashAttribute("mockOtp", mockOtp);
            }
            redirectAttributes.addFlashAttribute("successMessage", "Registration successful! Enter the 6-digit OTP to activate your account.");
            return "redirect:/verify-otp";
        } catch (Exception ex) {
            // Log exact registration or SMTP failure and preserve entered form fields on the page
            log.error("Registration failed for email {}: {}", request.getEmail(), ex.getMessage(), ex);
            model.addAttribute("roles", List.of(Role.ROLE_CUSTOMER, Role.ROLE_RESTAURANT, Role.ROLE_RIDER));
            model.addAttribute("errorMessage", ex.getMessage() != null ? ex.getMessage() : "Registration failed. Please check your details or email configuration.");
            return "auth/register";
        }
    }

    @GetMapping("/verify-otp")
    public String verifyOtpPage(@RequestParam(required = false) String email, Model model) {
        OtpVerifyRequestDto dto = new OtpVerifyRequestDto();
        if (email != null) {
            dto.setEmail(email);
        }
        model.addAttribute("otpRequest", dto);
        model.addAttribute("ttlSeconds", otpService.getRemainingOtpTtlSeconds(email));
        return "auth/verify-otp";
    }

    @PostMapping("/verify-otp")
    public String handleVerifyOtp(@Valid @ModelAttribute("otpRequest") OtpVerifyRequestDto request,
                                  BindingResult bindingResult,
                                  RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return "auth/verify-otp";
        }

        authService.verifyAccountOtp(request);
        redirectAttributes.addFlashAttribute("successMessage", "Account verified! You can now log in.");
        return "redirect:/login";
    }

    @PostMapping("/resend-otp")
    public String handleResendOtp(@RequestParam String email, RedirectAttributes redirectAttributes) {
        String mockOtp = authService.resendOtp(email);
        redirectAttributes.addAttribute("email", email.trim().toLowerCase());
        if (mockOtp != null) {
            redirectAttributes.addFlashAttribute("mockOtp", mockOtp);
        }
        redirectAttributes.addFlashAttribute("successMessage", "A new 6-digit OTP has been sent.");
        return "redirect:/verify-otp";
    }

    // ==================== STEP 1: CHECK REGISTERED EMAIL & SEND OTP ====================
    @GetMapping("/forgot-password")
    public String forgotPasswordPage(@AuthenticationPrincipal CustomUserDetails currentUser) {
        if (currentUser != null) {
            return "redirect:" + currentUser.getRole().getDefaultDashboardUrl();
        }
        return "auth/forgot-password";
    }

    @PostMapping("/forgot-password")
    public String handleForgotPassword(@RequestParam String email, RedirectAttributes redirectAttributes) {
        String normalizedEmail = email.trim().toLowerCase();
        Optional<UserEntity> userOpt = userRepository.findByEmail(normalizedEmail);

        if (userOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "No GeoFleet account found with that email address.");
            return "redirect:/forgot-password";
        }
        if (!userOpt.get().isEnabled()) {
            redirectAttributes.addFlashAttribute("errorMessage", "This account is suspended or pending initial OTP verification.");
            return "redirect:/forgot-password";
        }

        String mockOtp = otpService.generateAndSendPasswordResetOtp(normalizedEmail);
        redirectAttributes.addAttribute("email", normalizedEmail);
        if (mockOtp != null) {
            redirectAttributes.addFlashAttribute("mockOtp", mockOtp);
        }
        redirectAttributes.addFlashAttribute("successMessage", "Password reset OTP sent! Valid for 5 minutes.");
        return "redirect:/verify-reset-otp";
    }

    // ==================== STEP 2: VERIFY RESET OTP ONLY ==============================
    @GetMapping("/verify-reset-otp")
    public String verifyResetOtpPage(@RequestParam(required = false) String email, Model model) {
        if (email == null || email.isBlank()) {
            return "redirect:/forgot-password";
        }
        String normalized = email.trim().toLowerCase();
        model.addAttribute("email", normalized);
        model.addAttribute("ttlSeconds", otpService.getRemainingResetOtpTtlSeconds(normalized));
        return "auth/verify-reset-otp";
    }

    @PostMapping("/verify-reset-otp")
    public String handleVerifyResetOtp(@RequestParam String email,
                                       @RequestParam String otp,
                                       RedirectAttributes redirectAttributes) {
        String normalizedEmail = email.trim().toLowerCase();

        try {
            String resetToken = otpService.verifyPasswordResetOtpAndIssueToken(normalizedEmail, otp);
            redirectAttributes.addAttribute("email", normalizedEmail);
            redirectAttributes.addAttribute("token", resetToken);
            redirectAttributes.addFlashAttribute("successMessage", "OTP matched! Set your new password below.");
            return "redirect:/reset-password";
        } catch (InvalidOtpException ex) {
            redirectAttributes.addAttribute("email", normalizedEmail);
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/verify-reset-otp";
        }
    }

    // ==================== STEP 3: SET NEW PASSWORD ONLY ==============================
    @GetMapping("/reset-password")
    public String resetPasswordPage(@RequestParam(required = false) String email,
                                    @RequestParam(required = false) String token,
                                    Model model,
                                    RedirectAttributes redirectAttributes) {
        if (email == null || !otpService.isResetTokenValid(email, token)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Please verify your OTP before setting a new password.");
            return "redirect:/forgot-password";
        }
        model.addAttribute("email", email.trim().toLowerCase());
        model.addAttribute("token", token);
        return "auth/reset-password";
    }

    @PostMapping("/reset-password")
    @Transactional
    public String handleResetPassword(@RequestParam String email,
                                      @RequestParam String token,
                                      @RequestParam String newPassword,
                                      @RequestParam String confirmPassword,
                                      RedirectAttributes redirectAttributes) {
        String normalizedEmail = email.trim().toLowerCase();

        // 1. Check token validity without deleting it yet
        if (!otpService.isResetTokenValid(normalizedEmail, token)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Reset session expired or unauthorized. Please verify OTP again.");
            return "redirect:/forgot-password";
        }

        // 2. Validate length & confirmation match
        if (newPassword == null || newPassword.length() < 6) {
            redirectAttributes.addAttribute("email", normalizedEmail);
            redirectAttributes.addAttribute("token", token);
            redirectAttributes.addFlashAttribute("errorMessage", "New password must be at least 6 characters long.");
            return "redirect:/reset-password";
        }
        if (!newPassword.equals(confirmPassword)) {
            redirectAttributes.addAttribute("email", normalizedEmail);
            redirectAttributes.addAttribute("token", token);
            redirectAttributes.addFlashAttribute("errorMessage", "Passwords do not match. Please try again.");
            return "redirect:/reset-password";
        }

        UserEntity user = userRepository.findByEmail(normalizedEmail).orElse(null);
        if (user == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "Account not found.");
            return "redirect:/forgot-password";
        }

        // 3. Reject if new password matches existing password
        if (passwordEncoder.matches(newPassword, user.getPassword())) {
            redirectAttributes.addAttribute("email", normalizedEmail);
            redirectAttributes.addAttribute("token", token);
            redirectAttributes.addFlashAttribute("errorMessage", "Old and new password cannot be the same.");
            return "redirect:/reset-password";
        }

        // 4. Consume one-time Redis token & save updated BCrypt password
        try {
            otpService.validateAndConsumeResetToken(normalizedEmail, token);
        } catch (InvalidOtpException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/forgot-password";
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        redirectAttributes.addFlashAttribute("successMessage", "Password reset successful! Sign in with your new password.");
        return "redirect:/login";
    }
}