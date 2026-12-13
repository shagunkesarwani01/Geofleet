package com.example.geofleet.enums;

public enum Role {
    ROLE_CUSTOMER("/customer/restaurants"),
    ROLE_RESTAURANT("/restaurant/orders"),
    ROLE_RIDER("/rider/dashboard"),
    ROLE_ADMIN("/admin/fleet");

    private final String defaultDashboardUrl;

    Role(String defaultDashboardUrl) {
        this.defaultDashboardUrl = defaultDashboardUrl;
    }

    public String getDefaultDashboardUrl() {
        return defaultDashboardUrl;
    }
}