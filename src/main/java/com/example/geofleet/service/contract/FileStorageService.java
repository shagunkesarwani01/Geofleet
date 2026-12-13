package com.example.geofleet.service.contract;

import org.springframework.web.multipart.MultipartFile;

public interface FileStorageService {

    /**
     * Persists a validated menu/restaurant image and returns its publicly accessible URL path.
     */
    String storeMenuImage(MultipartFile file, Long restaurantId);

    /**
     * Deletes a previously stored image if it exists.
     */
    void deleteFile(String fileUrl);
}