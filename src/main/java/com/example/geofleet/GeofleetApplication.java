package com.example.geofleet;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@EnableAsync
@SpringBootApplication
public class GeofleetApplication {

	public static void main(String[] args) {
		SpringApplication.run(GeofleetApplication.class, args);
	}

}