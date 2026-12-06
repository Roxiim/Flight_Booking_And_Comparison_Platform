package com.flightplatform.backend.config;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.context.annotation.Configuration;
@Configuration
@OpenAPIDefinition(info=@Info(title="Flight Booking and Comparison Platform API",version="v1",description="REST API pentru căutarea, compararea și rezervarea zborurilor."))
public class OpenApiConfig { }
