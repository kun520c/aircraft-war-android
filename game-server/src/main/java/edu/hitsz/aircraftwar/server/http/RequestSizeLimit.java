package edu.hitsz.aircraftwar.server.http;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 两个 POST 都是短 JSON。MVC 在绑定 DTO 前检查长度，OkHttp 发送字符串时会自动填写。 */
@Configuration
class RequestSizeLimit implements WebMvcConfigurer, HandlerInterceptor {
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/v2/guests", "/api/v2/scores/solo");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!"POST".equals(request.getMethod())) return true;
        long length = request.getContentLengthLong();
        int limit = request.getRequestURI().endsWith("/guests") ? 512 : 2048;
        if (length < 0) throw new ApiException(ApiException.Code.LENGTH_REQUIRED);
        if (length > limit) throw new ApiException(ApiException.Code.REQUEST_TOO_LARGE);
        return true;
    }
}
