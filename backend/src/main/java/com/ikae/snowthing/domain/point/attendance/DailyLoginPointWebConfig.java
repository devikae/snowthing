package com.ikae.snowthing.domain.point.attendance;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import lombok.RequiredArgsConstructor;

/** 출석 적립 인터셉터를 /api/** 에 건다 (IKA-232). 꺼져 있으면 인터셉터는 플래그 하나만 보고 돌아간다. */
@Configuration
@RequiredArgsConstructor
public class DailyLoginPointWebConfig implements WebMvcConfigurer {

    private final DailyLoginPointRecorder recorder;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new DailyLoginPointInterceptor(recorder))
                .addPathPatterns("/api/**");
    }
}
