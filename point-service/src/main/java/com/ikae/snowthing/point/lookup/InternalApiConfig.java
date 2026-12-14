package com.ikae.snowthing.point.lookup;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 내부 API 경로에만 토큰 검사를 건다. 헬스체크(/actuator/health)는 배포 스크립트와 컨테이너 헬스체크가 토큰 없이 부른다. */
@Configuration
public class InternalApiConfig implements WebMvcConfigurer {

    private final ServiceTokenInterceptor interceptor;

    public InternalApiConfig(ServiceTokenInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns("/internal/**");
    }
}
