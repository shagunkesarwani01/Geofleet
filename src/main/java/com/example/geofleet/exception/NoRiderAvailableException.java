package com.example.geofleet.exception;

public class NoRiderAvailableException extends RuntimeException {
    public NoRiderAvailableException(String message) {
        super(message);
    }
}