package com.studyon;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class AiLectureSummaryQuizBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(AiLectureSummaryQuizBackendApplication.class, args);
	}

}
