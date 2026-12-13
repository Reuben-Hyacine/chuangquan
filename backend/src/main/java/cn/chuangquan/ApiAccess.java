package cn.chuangquan;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class ApiAccess extends OncePerRequestFilter {
    private final String scope;
    private final ObjectMapper json;

    ApiAccess(@Value("${app.scope}") String scope, ObjectMapper json) {
        this.scope = scope;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String route = request.getServletPath();
        boolean app = route.startsWith("/api/app/");
        boolean admin = route.startsWith("/api/admin/");
        if (app && "admin".equals(scope) || admin && "app".equals(scope)) {
            response.setStatus(404);
            response.setContentType("application/json");
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            json.writeValue(response.getOutputStream(), Api.body(40401, "请检查服务访问地址", null));
            return;
        }
        if (app || admin) {
            response.setHeader("Cache-Control", "no-store");
        }
        chain.doFilter(request, response);
    }
}

@Configuration
class ApiCors implements WebMvcConfigurer {
    private final String[] origins;

    ApiCors(@Value("${app.cors-origins}") String origins) {
        this.origins = Arrays.stream(origins.split(",")).map(String::strip).filter(origin -> !origin.isEmpty()).toArray(String[]::new);
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (origins.length > 0) {
            registry.addMapping("/api/admin/**").allowedOrigins(origins).allowedMethods("GET", "POST", "PUT", "OPTIONS")
                    .allowedHeaders("Authorization", "Content-Type").exposedHeaders("Content-Disposition").maxAge(600);
        }
    }
}

@RestController
class HealthController {
    @GetMapping("/health")
    Map<String, String> health() {
        return Map.of("status", "UP");
    }
}
