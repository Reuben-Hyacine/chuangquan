package cn.chuangquan;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/v1")
class AdminController {
    private final AuthService auth;
    private final CommunityService community;
    private final StreetService street;
    private final RewardsService rewards;

    AdminController(AuthService auth, CommunityService community, StreetService street, RewardsService rewards) {
        this.auth = auth;
        this.community = community;
        this.street = street;
        this.rewards = rewards;
    }

    @PostMapping("/auth/login")
    Map<String, Object> login(HttpServletRequest request, @RequestBody Map<String, Object> fields) {
        return Api.ok(auth.login(request, new Input(fields)));
    }

    @GetMapping("/dashboard")
    Map<String, Object> dashboard(HttpServletRequest request) {
        auth.adminUser(request);
        return Api.ok(street.dashboard());
    }

    @GetMapping("/reports")
    Map<String, Object> reports(HttpServletRequest request) {
        auth.adminUser(request);
        return Api.ok(community.reports(null, 500));
    }

    @PostMapping("/reports/{id}/review")
    Map<String, Object> reviewReport(HttpServletRequest request, @PathVariable long id, @RequestBody Map<String, Object> fields) {
        return Api.ok(community.reviewReport(auth.adminUser(request), id, new Input(fields)));
    }

    @GetMapping("/volunteers")
    Map<String, Object> volunteers(HttpServletRequest request) {
        auth.adminUser(request);
        return Api.ok(community.volunteersForAdmin(500));
    }

    @PostMapping("/volunteers/{id}/approve")
    Map<String, Object> approveVolunteer(HttpServletRequest request, @PathVariable long id,
                                         @RequestBody(required = false) Map<String, Object> fields) {
        return Api.ok(community.reviewVolunteer(auth.adminUser(request), id, true, new Input(fields == null ? Map.of() : fields)));
    }

    @PostMapping("/volunteers/{id}/reject")
    Map<String, Object> rejectVolunteer(HttpServletRequest request, @PathVariable long id, @RequestBody Map<String, Object> fields) {
        return Api.ok(community.reviewVolunteer(auth.adminUser(request), id, false, new Input(fields)));
    }

    @GetMapping("/activities")
    Map<String, Object> activities(HttpServletRequest request) {
        auth.adminUser(request);
        return Api.ok(community.activities(null, null));
    }

    @PostMapping("/activities")
    Map<String, Object> createActivity(HttpServletRequest request, @RequestBody Map<String, Object> fields) {
        return Api.ok(community.saveActivity(auth.adminWrite(request), null, new Input(fields)));
    }

    @PutMapping("/activities/{id}")
    Map<String, Object> updateActivity(HttpServletRequest request, @PathVariable long id, @RequestBody Map<String, Object> fields) {
        return Api.ok(community.saveActivity(auth.adminWrite(request), id, new Input(fields)));
    }

    @GetMapping("/checkins")
    Map<String, Object> checkins(HttpServletRequest request) {
        auth.adminUser(request);
        return Api.ok(community.checkins(null, null));
    }

    @GetMapping("/points")
    Map<String, Object> points(HttpServletRequest request) {
        auth.adminUser(request);
        return Api.ok(rewards.points(null));
    }

    @GetMapping("/{kind:notices|articles}")
    Map<String, Object> publications(HttpServletRequest request, @PathVariable String kind) {
        auth.adminUser(request);
        return Api.ok(street.publications("articles".equals(kind), true));
    }

    @PostMapping("/{kind:notices|articles}")
    Map<String, Object> createPublication(HttpServletRequest request, @PathVariable String kind, @RequestBody Map<String, Object> fields) {
        return Api.ok(street.savePublication(auth.adminWrite(request), null, "articles".equals(kind), new Input(fields)));
    }

    @PutMapping("/{kind:notices|articles}/{id}")
    Map<String, Object> updatePublication(HttpServletRequest request, @PathVariable String kind, @PathVariable long id,
                                          @RequestBody Map<String, Object> fields) {
        return Api.ok(street.savePublication(auth.adminWrite(request), id, "articles".equals(kind), new Input(fields)));
    }

    @GetMapping("/rewards")
    Map<String, Object> rewards(HttpServletRequest request) {
        auth.adminUser(request);
        return Api.ok(rewards.rewards(true));
    }

    @PostMapping("/rewards")
    Map<String, Object> createReward(HttpServletRequest request, @RequestBody Map<String, Object> fields) {
        return Api.ok(rewards.saveReward(auth.adminWrite(request), null, new Input(fields)));
    }

    @PutMapping("/rewards/{id}")
    Map<String, Object> updateReward(HttpServletRequest request, @PathVariable long id, @RequestBody Map<String, Object> fields) {
        return Api.ok(rewards.saveReward(auth.adminWrite(request), id, new Input(fields)));
    }

    @GetMapping("/redeem-orders")
    Map<String, Object> orders(HttpServletRequest request) {
        auth.adminUser(request);
        return Api.ok(rewards.orders(null, 500));
    }

    @PostMapping("/redeem-orders/{id}/verify")
    Map<String, Object> verify(HttpServletRequest request, @PathVariable long id, @RequestBody Map<String, Object> fields) {
        return Api.ok(rewards.settle(auth.adminWrite(request), id, true, new Input(fields).text("redeemCode", 6, "礼品兑换码")));
    }

    @PostMapping("/redeem-orders/{id}/cancel")
    Map<String, Object> cancel(HttpServletRequest request, @PathVariable long id) {
        return Api.ok(rewards.settle(auth.adminWrite(request), id, false, ""));
    }

    @GetMapping("/export/{kind}")
    ResponseEntity<byte[]> export(HttpServletRequest request, @PathVariable String kind) {
        byte[] bytes = street.export(auth.adminWrite(request), kind);
        String label = switch (kind) {
            case "reports" -> "问题上报";
            case "volunteers" -> "志愿者名册";
            default -> "兑换核销";
        };
        String disposition = ContentDisposition.attachment().filename("创全-" + label + ".xlsx", StandardCharsets.UTF_8).build().toString();
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .contentLength(bytes.length).body(bytes);
    }
}
