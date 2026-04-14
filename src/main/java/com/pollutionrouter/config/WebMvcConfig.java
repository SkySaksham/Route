package com.pollutionrouter.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.File;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/output/**")
                .addResourceLocations("file:" + new File("output").getAbsolutePath() + "/");
                
        registry.addResourceHandler("/data/**")
                .addResourceLocations("file:" + new File("data").getAbsolutePath() + "/");
    }

    @Override
    public void addViewControllers(org.springframework.web.servlet.config.annotation.ViewControllerRegistry registry) {
        registry.addViewController("/").setViewName("forward:/web/index.html");
    }
}
