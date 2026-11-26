package edu.hitsz.aircraftwar.server.guest;

import edu.hitsz.aircraftwar.server.http.ApiException;
import edu.hitsz.aircraftwar.server.http.JsonBody;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.Set;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v2")
public class GuestController {
    private final GuestService guests;
    private final JsonBody bodies;

    GuestController(GuestService guests, JsonBody bodies) {
        this.guests = guests;
        this.bodies = bodies;
    }

    @PostMapping("/guests")
    public ResponseEntity<GuestService.Created> create(HttpServletRequest request) {
        if (request.getQueryString() != null) throw new ApiException(ApiException.Code.INVALID_REQUEST);
        var name = bodies.readObject(request, 512, Set.of("nickname")).get("nickname");
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(guests.create(name.textValue()));
    }

    @GetMapping("/me")
    public Map<String, Object> me(HttpServletRequest request) {
        if (request.getQueryString() != null) throw new ApiException(ApiException.Code.INVALID_REQUEST);
        Guest guest = guests.require(Collections.list(request.getHeaders("Authorization")));
        return Map.of("playerId", guest.playerId(), "nickname", guest.nickname());
    }
}
