package com.pollutionrouter.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.*;

import java.io.File;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    /**
     * Serve the output/ and data/ directories as static resources so the
     * frontend can GET /output/graph.json and /output/path.json directly.
     */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/output/**")
                .addResourceLocations("file:" + new File("output").getAbsolutePath() + "/");

        registry.addResourceHandler("/data/**")
                .addResourceLocations("file:" + new File("data").getAbsolutePath() + "/");
    }

    /**
     * Redirect bare "/" to the bundled frontend HTML.
     */
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/").setViewName("forward:/web/index.html");
    }

    /**
     * Allow any origin to call our API and static output files.
     * This lets the VayuPath standalone HTML (file:// or a different port)
     * reach http://localhost:8080/api/* without CORS errors.
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);

        registry.addMapping("/output/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }
}
