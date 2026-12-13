package cn.chuangquan;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/app/v1")
class AppController {
    private final AuthService auth;
    private final CommunityService community;
    private final StreetService street;
    private final RewardsService rewards;

    AppController(AuthService auth, CommunityService community, StreetService street, RewardsService rewards) {
        this.auth = auth;
        this.community = community;
        this.street = street;
        this.rewards = rewards;
    }

    @PostMapping("/auth/login")
    Map<String, Object> login(HttpServletRequest request) {
        return me(request);
    }

    @GetMapping("/me")
    Map<String, Object> me(HttpServletRequest request) {
        return Api.ok(auth.profile(auth.appUser(request)));
    }

    @PutMapping("/me/phone")
    Map<String, Object> phone(HttpServletRequest request, @RequestBody Map<String, Object> fields) {
        return Api.ok(auth.bindPhone(auth.appUser(request), new Input(fields)));
    }

    @GetMapping("/reports")
    Map<String, Object> reports(HttpServletRequest request) {
        return Api.ok(community.reports(auth.appUser(request), 500));
    }

    @PostMapping("/reports")
    Map<String, Object> report(HttpServletRequest request, @RequestBody Map<String, Object> fields,
                               @RequestHeader(name = "Idempotency-Key", required = false) String key) {
        return Api.ok(community.report(auth.appUser(request), new Input(fields), requestKey(key)));
    }

    @PostMapping("/volunteer/apply")
    Map<String, Object> apply(HttpServletRequest request, @RequestBody Map<String, Object> fields) {
        Map<String, Object> input = new java.util.LinkedHashMap<>(fields);
        input.putIfAbsent("relation", "本人");
        return Api.ok(community.addVolunteer(auth.appUser(request), new Input(input)));
    }

    @GetMapping("/volunteers")
    Map<String, Object> volunteers(HttpServletRequest request,
                                   @RequestHeader(name = "X-Member", required = false) String member) {
        return Api.ok(community.volunteers(auth.appUser(request), member));
    }

    @PostMapping("/volunteers")
    Map<String, Object> addVolunteer(HttpServletRequest request, @RequestBody Map<String, Object> fields) {
        return Api.ok(community.addVolunteer(auth.appUser(request), new Input(fields)));
    }

    @PutMapping("/volunteers/{id}")
    Map<String, Object> updateVolunteer(HttpServletRequest request, @PathVariable long id,
                                        @RequestBody Map<String, Object> fields) {
        return Api.ok(community.updateVolunteer(auth.appUser(request), id, new Input(fields)));
    }

    @PostMapping("/volunteers/{id}/verify")
    Map<String, Object> verifyVolunteer(HttpServletRequest request, @PathVariable long id,
                                        @RequestBody Map<String, Object> fields) {
        return Api.ok(community.verifyVolunteer(auth.appUser(request), id, new Input(fields)));
    }

    @GetMapping("/volunteer/me")
    Map<String, Object> volunteer(HttpServletRequest request,
                                  @RequestHeader(name = "X-Member", required = false) String member) {
        return Api.ok(community.volunteer(auth.appUser(request), member));
    }

    @GetMapping("/activities")
    Map<String, Object> activities(HttpServletRequest request,
                                   @RequestHeader(name = "X-Member", required = false) String member) {
        return Api.ok(community.activities(auth.appUser(request), member));
    }

    @PostMapping("/activities/{id}/enroll")
    Map<String, Object> enroll(HttpServletRequest request, @PathVariable long id,
                               @RequestHeader(name = "X-Member", required = false) String member) {
        return Api.ok(community.enroll(auth.appUser(request), member, id));
    }

    @PostMapping("/checkins")
    Map<String, Object> checkin(HttpServletRequest request, @RequestBody Map<String, Object> fields,
                                @RequestHeader(name = "X-Member", required = false) String member) {
        return Api.ok(community.checkin(auth.appUser(request), member, new Input(fields)));
    }

    @GetMapping("/checkins/me")
    Map<String, Object> checkins(HttpServletRequest request,
                                 @RequestHeader(name = "X-Member", required = false) String member) {
        return Api.ok(community.checkins(auth.appUser(request), member));
    }

    @GetMapping("/points")
    Map<String, Object> points(HttpServletRequest request) {
        return Api.ok(rewards.points(auth.appUser(request)));
    }

    @GetMapping("/rewards")
    Map<String, Object> rewards(HttpServletRequest request) {
        auth.appUser(request);
        return Api.ok(rewards.rewards(false));
    }

    @GetMapping("/rewards/{id}")
    Map<String, Object> reward(HttpServletRequest request, @PathVariable long id) {
        auth.appUser(request);
        return Api.ok(rewards.reward(id));
    }

    @PostMapping("/rewards/{id}/redeem")
    Map<String, Object> redeem(HttpServletRequest request, @PathVariable long id,
                               @RequestHeader(name = "Idempotency-Key", required = false) String key) {
        return Api.ok(rewards.redeem(auth.appUser(request), id, requestKey(key)));
    }

    @GetMapping("/redeem-orders/me")
    Map<String, Object> orders(HttpServletRequest request) {
        return Api.ok(rewards.orders(auth.appUser(request), 500));
    }

    @GetMapping("/notices")
    Map<String, Object> notices(HttpServletRequest request) {
        auth.appUser(request);
        return Api.ok(street.publications(false, false));
    }

    @GetMapping("/articles")
    Map<String, Object> articles(HttpServletRequest request) {
        auth.appUser(request);
        return Api.ok(street.publications(true, false));
    }

    private static String requestKey(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (!value.matches("[A-Za-z0-9._:-]{1,80}")) {
            throw new ApiException(400, "请使用有效的提交编号");
        }
        return value;
    }
}
