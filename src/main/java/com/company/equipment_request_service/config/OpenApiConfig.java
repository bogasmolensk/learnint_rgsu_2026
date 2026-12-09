package com.company.equipment_request_service.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI equipmentRequestOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Equipment Request Service API")
                        .version("1.0")
                        .description("""
                                Сервис заявок на оборудование.
                                Сотрудник создаёт заявку и отправляет на рассмотрение,
                                ответственный принимает решение.
                                Авторизация: HTTP Basic. Демо-пользователи:
                                emp_one / demo-emp1 (EMPLOYEE),
                                appr_one / demo-appr1 (APPROVER).
                                HTTP Basic предназначен для учебного окружения;
                                вне него требуется HTTPS.
                                """))
                .components(new Components().addSecuritySchemes("basicAuth",
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("basic")))
                .addSecurityItem(new SecurityRequirement().addList("basicAuth"));
    }
}