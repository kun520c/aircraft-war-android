package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.server.guest.Guest;
import edu.hitsz.aircraftwar.server.guest.GuestService;
import edu.hitsz.aircraftwar.server.http.ApiException;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.server.HandshakeInterceptor;

@Configuration
@EnableWebSocket
@EnableScheduling
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class WebSocketConfig implements WebSocketConfigurer, HandshakeInterceptor {
    private final GuestService guests;
    private final BattleWebSocketHandler handler;

    WebSocketConfig(GuestService guests, BattleWebSocketHandler handler) {
        this.guests = guests;
        this.handler = handler;
    }

    @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws/v3/battle").addInterceptors(this);
    }

    @Override public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
            WebSocketHandler handler, Map<String, Object> attributes) {
        if (request.getURI().getRawQuery() != null) {
            response.setStatusCode(HttpStatus.BAD_REQUEST);
            return false;
        }
        try {
            Guest guest = guests.require(request.getHeaders().get("Authorization"));
            attributes.put("guest", guest);
            return true;
        } catch (ApiException rejected) {
            response.setStatusCode(rejected.code.status);
        } catch (DataAccessException unavailable) {
            response.setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
        }
        return false;
    }

    @Override public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
            WebSocketHandler handler, Exception failure) { }
}
