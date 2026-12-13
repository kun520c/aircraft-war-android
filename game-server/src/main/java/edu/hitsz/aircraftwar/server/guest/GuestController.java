package edu.hitsz.aircraftwar.server.guest;

import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** 创建游客只收昵称。再次登录时，游客身份由请求头里的凭据决定。 */
@RestController
@RequestMapping("/api/v2")
public class GuestController {
    public record CreateGuest(String nickname) { }

    private final GuestService guests;

    GuestController(GuestService guests) {
        this.guests = guests;
    }

    @PostMapping("/guests")
    public ResponseEntity<GuestService.Created> create(@RequestBody CreateGuest request) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(guests.create(request.nickname()));
    }

    @GetMapping("/me")
    public Guest me(@RequestHeader(value = "Authorization", required = false) List<String> authorization) {
        return guests.require(authorization);
    }
}
