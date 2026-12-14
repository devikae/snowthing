package com.ikae.snowthing.global.security.token;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(TokenAuthProperties.class)
public class TokenAuthConfig {}
