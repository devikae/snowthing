package com.ikae.snowthing.domain.auth.app;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(AppAuthProperties.class)
public class AppAuthConfig {}
