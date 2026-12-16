package cn.chuangquan;

import cn.chuangquan.media.MediaAssets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
class CommunityService {
    static final Set<String> CATEGORIES = Set.of("ENVIRONMENT", "PARKING", "SAFETY", "OTHER");
    static final Set<String> RELATIONS = Set.of("本人", "配偶", "子女", "父母", "其他");
    static final int MEMBER_LIMIT = 5;
    private static final Set<String> TASK_STATES = Set.of("DRAFT", "PUBLISHED", "CLOSED");
    private static final String REPORT_SELECT = """
            SELECT r.id,r.user_id,r.source,r.type,r.description,r.file_ids,r.lat,r.lng,r.address,r.status,r.result,r.created_at,
                   u.display_name,u.phone_masked
              FROM report r JOIN app_user u ON u.id=r.user_id
            """;
    private static final String ACTIVITY_SELECT = """
            SELECT a.*, (SELECT COUNT(*) FROM enrollment e WHERE e.activity_id=a.id) AS enrolled_count
              FROM activity a
            """;
    private static final String CHECKIN_SELECT = """
            SELECT c.id,c.activity_id,c.user_id,c.volunteer_id,a.title AS activity_title,u.display_name,c.type,c.checked_at,c.minutes,
                   c.file_id,c.lat,c.lng,c.accuracy FROM checkin c JOIN activity a ON a.id=c.activity_id
                   JOIN app_user u ON u.id=c.user_id
            """;
    private static final String MEMBER_SELECT = """
            SELECT v.id,v.user_id,v.real_name,v.community,v.relation,v.status,v.volunteer_no,v.result,
                   v.id_card_masked,v.birth_date,v.gender,v.avatar_file_id,v.verify_status,v.verify_method,v.verified_at,v.created_at,
                   COALESCE((SELECT SUM(c.minutes) FROM checkin c WHERE c.volunteer_id=v.id AND c.type='OUT'),0) AS total_minutes,
                   COALESCE((SELECT COUNT(DISTINCT c.activity_id) FROM checkin c WHERE c.volunteer_id=v.id),0) AS activity_count,
                   COALESCE((SELECT SUM(p.points) FROM point_log p WHERE p.volunteer_id=v.id),0) AS total_points
              FROM volunteer v
            """;
    private static final String MEMBER_ORDER = " ORDER BY CASE v.status WHEN 'APPROVED' THEN 0 WHEN 'PENDING' THEN 1 ELSE 2 END,v.id";
    private final Db db;
    private final MediaAssets media;
    private final AuthService auth;
    private final int reportPoints;
    private final int servicePoints;
    private final String authMode;
    private final boolean faceEnabled;

    CommunityService(Db db, MediaAssets media, AuthService auth, @Value("${APP_REPORT_POINTS:5}") int reportPoints,
                     @Value("${APP_SERVICE_POINTS:10}") int servicePoints, @Value("${app.auth.mode}") String authMode,
                     @Value("${app.face.enabled:false}") boolean faceEnabled) {
        if (reportPoints < 1 || servicePoints < 1) {
            throw new IllegalStateException("请将上报和志愿服务积分分值设为正整数");
        }
        this.db = db;
        this.media = media;
        this.auth = auth;
        this.reportPoints = reportPoints;
        this.servicePoints = servicePoints;
        this.authMode = authMode;
        this.faceEnabled = faceEnabled;
    }

    List<Map<String, Object>> reports(Long userId, int limit) {
        List<Map<String, Object>> rows = userId == null
                ? db.list(REPORT_SELECT + " ORDER BY r.id DESC LIMIT ?", limit)
                : db.list(REPORT_SELECT + " WHERE r.user_id=? ORDER BY r.id DESC LIMIT ?", userId, limit);
        return rows.stream().map(row -> reportView(row, userId == null)).toList();
    }

    Map<String, Object> report(long userId, Input input, String requestKey) {
        Map<String, Object> user = db.require("SELECT role,phone_masked FROM app_user WHERE id=? FOR UPDATE", userId);
        if (requestKey != null) {
            var previous = db.find(REPORT_SELECT + " WHERE r.user_id=? AND r.request_key=?", userId, requestKey);
            if (previous != null) {
                return reportView(previous, false);
            }
        }
        if (user.get("phoneMasked") == null) {
            throw new ApiException(409, "请绑定手机号后提交上报");
        }
        String category = input.choice("type", CATEGORIES, "问题分类");
        List<String> files = input.files();
        for (String file : files) {
            media.requireOwned(file, userId);
        }
        long id = db.insert("""
                INSERT INTO report (user_id,source,type,description,file_ids,lat,lng,address,status,created_at,request_key)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """, userId, user.get("role"), category, input.text("description", 1000, "问题描述"), String.join(",", files),
                input.latitude(), input.longitude(), input.text("address", 300, "发生地点"), "SUBMITTED", Db.now(), requestKey);
        return reportView(db.require(REPORT_SELECT + " WHERE r.id=?", id), false);
    }

    Map<String, Object> reviewReport(long adminId, long id, Input input) {
        String next = input.choice("status", Set.of("ACCEPTED", "REJECTED", "DONE"), "办理状态");
        Map<String, Object> record = db.require("SELECT id,user_id,status,source FROM report WHERE id=? FOR UPDATE", id);
        String current = (String) record.get("status");
        if (!current.equals(next)) {
            boolean allowed = "SUBMITTED".equals(current) && Set.of("ACCEPTED", "REJECTED").contains(next)
                    || "ACCEPTED".equals(current) && "DONE".equals(next);
            if (!allowed) {
                throw new ApiException(409, "请刷新后按当前办理状态操作");
            }
            String result = "REJECTED".equals(next) || "DONE".equals(next)
                    ? input.text("result", 500, "办理说明") : input.optional("result", 500, "办理说明");
            db.update("UPDATE report SET status=?,result=? WHERE id=?", next, result, id);
            if ("ACCEPTED".equals(next) && "VOLUNTEER".equals(record.get("source"))) {
                addPoints(Db.number(record, "userId"), null, reportPoints, "REPORT", id);
            }
            db.audit(adminId, "REPORT_" + next, id);
        }
        return reportView(db.require(REPORT_SELECT + " WHERE r.id=?", id), true);
    }

    private Map<String, Object> reportView(Map<String, Object> row, boolean admin) {
        String value = (String) row.get("fileIds");
        row.put("fileIds", value.isBlank() ? List.of() : Arrays.asList(value.split(",")));
        if (!admin) {
            row.remove("phoneMasked");
            row.remove("displayName");
        }
        return row;
    }

    Map<String, Object> volunteers(long userId, String member) {
        List<Map<String, Object>> members = db.list(MEMBER_SELECT + " WHERE v.user_id=?" + MEMBER_ORDER, userId);
        Long active = activeId(userId, member, members);
        return Map.of("members", members, "activeId", active == null ? 0L : active, "limit", MEMBER_LIMIT);
    }

    Map<String, Object> volunteer(long userId, String member) {
        return activeMember(userId, member);
    }

    /** 本地开发或体验版：不走真实人脸核身，登记时直接标记为演示实名。 */
    private boolean demoVerify() {
        return "local".equals(authMode) || auth.trialMode();
    }

    Map<String, Object> addVolunteer(long userId, Input input) {
        String name = input.text("realName", 80, "姓名");
        String community = input.text("community", 100, "所属社区");
        String relation = input.choice("relation", RELATIONS, "与本人关系");
        RealName real = RealName.parse(input.text("idCard", 18, "身份证号"));
        db.require("SELECT id FROM app_user WHERE id=? FOR UPDATE", userId);
        if (db.total("SELECT COUNT(*) FROM volunteer WHERE user_id=?", userId) >= MEMBER_LIMIT) {
            throw new ApiException(409, "每个账号最多登记 " + MEMBER_LIMIT + " 名志愿者");
        }
        String hash = auth.fingerprint(real.idCard());
        if (db.find("SELECT id FROM volunteer WHERE id_card_hash=?", hash) != null) {
            throw new ApiException(409, "该身份证已登记志愿者，请直接切换使用");
        }
        long id = db.insert("""
                INSERT INTO volunteer (user_id,real_name,community,status,relation,id_card_cipher,id_card_masked,
                                       id_card_hash,birth_date,gender,verify_status,verify_method,verified_at,created_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, userId, name, community, "PENDING", relation, auth.seal(real.idCard()), RealName.mask(real.idCard()),
                hash, real.birthDate(), real.gender(), demoVerify() ? "VERIFIED" : "UNVERIFIED",
                demoVerify() ? "DEMO" : null, demoVerify() ? Db.now() : null, Db.now());
        return view(db.require(MEMBER_SELECT + " WHERE v.id=?", id));
    }

    Map<String, Object> updateVolunteer(long userId, long id, Input input) {
        Map<String, Object> row = db.require("SELECT * FROM volunteer WHERE id=? AND user_id=? FOR UPDATE", id, userId);
        String status = (String) row.get("status");
        String avatar = input.optional("avatarFileId", 180, "头像");
        if (avatar != null && !avatar.isBlank()) {
            media.requireOwned(avatar, userId);
        } else {
            avatar = null;
        }
        String name = input.optional("realName", 80, "姓名");
        String community = input.optional("community", 100, "所属社区");
        if (name == null || name.isBlank()) {
            name = null;
        }
        if (community == null || community.isBlank()) {
            community = (String) row.get("community");
        }
        if ("APPROVED".equals(status)) {
            if (name != null && !name.equals(row.get("realName"))) {
                throw new ApiException(409, "已通过审核的成员姓名请联系街道修改");
            }
            db.update("UPDATE volunteer SET community=?,avatar_file_id=COALESCE(?,avatar_file_id) WHERE id=?",
                    community, avatar, id);
        } else {
            String targetName = name == null ? (String) row.get("realName") : name;
            String relation = input.optional("relation", 20, "与本人关系");
            if (relation == null || !RELATIONS.contains(relation)) {
                relation = (String) row.get("relation");
            }
            db.update("""
                    UPDATE volunteer SET real_name=?,community=?,relation=?,avatar_file_id=COALESCE(?,avatar_file_id),
                           status='PENDING',result=NULL WHERE id=?
                    """, targetName, community, relation, avatar, id);
        }
        return view(db.require(MEMBER_SELECT + " WHERE v.id=?", id));
    }

    List<Map<String, Object>> volunteersForAdmin(int limit) {
        return db.list("""
                SELECT v.id,v.user_id,v.real_name,v.community,v.relation,v.status,v.volunteer_no,v.result,
                       v.id_card_masked,v.birth_date,v.gender,v.avatar_file_id,v.created_at,u.phone_masked
                FROM volunteer v JOIN app_user u ON u.id=v.user_id ORDER BY v.id DESC LIMIT ?
                """, limit);
    }

    Map<String, Object> reviewVolunteer(long adminId, long id, boolean approve, Input input) {
        var row = db.require("SELECT user_id,status,real_name,verify_status FROM volunteer WHERE id=? FOR UPDATE", id);
        if (approve && !"VERIFIED".equals(row.get("verify_status"))) {
            if (demoVerify()) {
                db.update("UPDATE volunteer SET verify_status='VERIFIED',verify_method='DEMO',verified_at=? WHERE id=?", Db.now(), id);
            } else {
                throw new ApiException(409, "该成员尚未完成实名核身，暂不能通过审核");
            }
        }
        long userId = Db.number(row, "userId");
        String current = (String) row.get("status");
        String status = approve ? "APPROVED" : "REJECTED";
        if (!status.equals(current)) {
            if (!"PENDING".equals(current) && !"APPROVED".equals(current)) {
                throw new ApiException(409, "请刷新后选择待审核登记");
            }
            if ("APPROVED".equals(current)) {
                throw new ApiException(409, "该成员已通过审核，无需重复操作");
            }
            String result = approve ? input.optional("result", 500, "审核说明") : input.text("result", 500, "补充说明");
            String volunteerNo = approve ? String.format("CQ-%d-%06d", Db.now().getYear(), id) : null;
            db.update("UPDATE volunteer SET status=?,volunteer_no=?,result=? WHERE id=?", status, volunteerNo, result, id);
            if (approve) {
                db.update("UPDATE app_user SET role='VOLUNTEER' WHERE id=?", userId);
                db.update("UPDATE app_user SET display_name=? WHERE id=? AND (display_name='居民用户' OR display_name='微信用户')",
                        row.get("realName"), userId);
            }
            db.audit(adminId, "VOLUNTEER_" + status, id);
        }
        return view(db.require(MEMBER_SELECT + " WHERE v.id=?", id));
    }

    Map<String, Object> verifyVolunteer(long userId, long id, Input input) {
        Map<String, Object> row = db.require("SELECT * FROM volunteer WHERE id=? AND user_id=? FOR UPDATE", id, userId);
        if ("VERIFIED".equals(row.get("verifyStatus"))) {
            return view(db.require(MEMBER_SELECT + " WHERE v.id=?", id));
        }
        String method = input.text("method", 20, "核身方式");
        switch (method) {
            case "DEMO" -> {
                if (!demoVerify()) {
                    throw new ApiException(403, "仅体验版支持演示实名，正式环境请走人脸核身");
                }
            }
            case "FACE" -> {
                if (!faceEnabled) {
                    throw new ApiException(501, "人脸核身尚未接入，请街道在云环境完成腾讯云慧眼开通后启用");
                }
            }
            case "ID_CARD" -> { }
            default -> throw new ApiException(400, "请选择实名核身方式");
        }
        db.update("UPDATE volunteer SET verify_status='VERIFIED',verify_method=?,verified_at=? WHERE id=?",
                method, Db.now(), id);
        return view(db.require(MEMBER_SELECT + " WHERE v.id=?", id));
    }

    private Map<String, Object> activeMember(long userId, String member) {
        Long id = activeId(userId, member, null);
        return id == null ? null : view(db.require(MEMBER_SELECT + " WHERE v.id=? AND v.user_id=?", id, userId));
    }

    private Long activeId(long userId, String member, List<Map<String, Object>> known) {
        if (member != null && !member.isBlank()) {
            long id;
            try {
                id = Long.parseLong(member.trim());
            } catch (NumberFormatException invalid) {
                throw new ApiException(400, "请选择本账号下的志愿者成员");
            }
            var owned = db.find(MEMBER_SELECT + " WHERE v.id=? AND v.user_id=?", id, userId);
            if (owned == null) {
                throw new ApiException(404, "请选择本账号下的志愿者成员");
            }
            return id;
        }
        List<Map<String, Object>> rows = known != null ? known : db.list(MEMBER_SELECT + " WHERE v.user_id=?" + MEMBER_ORDER, userId);
        return rows.isEmpty() ? null : Db.number(rows.get(0), "id");
    }

    private Map<String, Object> requireMember(long userId, String member) {
        Map<String, Object> row = activeMember(userId, member);
        if (row == null) {
            throw new ApiException(403, "请先为家庭成员完成志愿者登记");
        }
        if (!"APPROVED".equals(row.get("status"))) {
            throw new ApiException(403, "当前成员的登记尚未通过审核");
        }
        return row;
    }

    private static Map<String, Object> view(Map<String, Object> row) {
        row.remove("idCardCipher");
        row.remove("idCardHash");
        return row;
    }

    List<Map<String, Object>> activities(Long userId, String member) {
        if (userId == null) {
            return db.list(ACTIVITY_SELECT + " ORDER BY a.start_at DESC,a.id DESC LIMIT 500");
        }
        Long memberId = activeId(userId, member, null);
        List<Map<String, Object>> rows = db.list(ACTIVITY_SELECT + """
                WHERE a.status='PUBLISHED'
                   OR EXISTS (SELECT 1 FROM enrollment e WHERE e.activity_id=a.id AND e.volunteer_id=?)
                ORDER BY a.start_at,a.id LIMIT 500
                """, memberId);
        List<Map<String, Object>> participation = memberId == null ? List.of() : db.list("""
                SELECT e.activity_id,c.type FROM enrollment e LEFT JOIN checkin c ON c.enrollment_id=e.id WHERE e.volunteer_id=?
                """, memberId);
        for (var row : rows) {
            long activity = Db.number(row, "id");
            var mine = participation.stream().filter(item -> Db.number(item, "activityId") == activity).toList();
            row.put("enrolled", !mine.isEmpty());
            row.put("checkedIn", mine.stream().anyMatch(item -> "IN".equals(item.get("type"))));
            row.put("checkedOut", mine.stream().anyMatch(item -> "OUT".equals(item.get("type"))));
        }
        return rows;
    }

    Map<String, Object> saveActivity(long adminId, Long id, Input input) {
        String title = input.text("title", 120, "项目名称");
        String type = input.choice("type", CATEGORIES, "项目分类");
        String description = input.optional("description", 2000, "项目说明");
        var start = input.time("startAt", "开始时间", true);
        var end = input.time("endAt", "结束时间", true);
        if (!end.isAfter(start)) {
            throw new ApiException(400, "请选择开始时间之后的结束时间");
        }
        String address = input.text("address", 300, "集合地点");
        BigDecimal lat = input.latitude();
        BigDecimal lng = input.longitude();
        int radius = input.integer("radiusM", 1, 10000, "定位范围");
        int quota = input.integer("quota", 1, 50000, "活动名额");
        String status = input.choice("status", TASK_STATES, "发布状态");
        if (id == null) {
            id = db.insert("""
                    INSERT INTO activity (title,type,description,start_at,end_at,address,lat,lng,radius_m,quota,status)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?)
                    """, title, type, description, start, end, address, lat, lng, radius, quota, status);
        } else {
            db.require("SELECT id FROM activity WHERE id=? FOR UPDATE", id);
            long enrolled = db.total("SELECT COUNT(*) FROM enrollment WHERE activity_id=?", id);
            if (enrolled > quota || enrolled > 0 && "DRAFT".equals(status)) {
                throw new ApiException(409, "已有报名记录，请保留已发布或已结束状态及相应名额");
            }
            db.update("""
                    UPDATE activity SET title=?,type=?,description=?,start_at=?,end_at=?,address=?,lat=?,lng=?,radius_m=?,quota=?,status=? WHERE id=?
                    """, title, type, description, start, end, address, lat, lng, radius, quota, status, id);
        }
        db.audit(adminId, "ACTIVITY_SAVE", id);
        return db.require(ACTIVITY_SELECT + " WHERE a.id=?", id);
    }

    Map<String, Object> enroll(long userId, String member, long activityId) {
        Map<String, Object> current = requireMember(userId, member);
        long volunteerId = Db.number(current, "id");
        var activity = db.require("SELECT status,end_at,quota FROM activity WHERE id=? FOR UPDATE", activityId);
        var existing = db.find("SELECT id FROM enrollment WHERE activity_id=? AND volunteer_id=?", activityId, volunteerId);
        if (existing != null) {
            return existing;
        }
        if (!"PUBLISHED".equals(activity.get("status")) || Db.now().isAfter(Db.time(activity, "endAt"))) {
            throw new ApiException(409, "请选择开放报名的活动");
        }
        if (db.total("SELECT COUNT(*) FROM enrollment WHERE activity_id=?", activityId) >= Db.number(activity, "quota")) {
            throw new ApiException(409, "当前项目名额已满，请选择其他项目");
        }
        return Map.of("id", db.insert("INSERT INTO enrollment (activity_id,user_id,volunteer_id,created_at) VALUES (?,?,?,?)",
                activityId, userId, volunteerId, Db.now()));
    }

    Map<String, Object> checkin(long userId, String member, Input input) {
        Map<String, Object> current = requireMember(userId, member);
        long volunteerId = Db.number(current, "id");
        long activityId = input.id("activityId", "服务项目");
        String type = input.choice("type", Set.of("IN", "OUT"), "打卡类型");
        var activity = db.require("SELECT * FROM activity WHERE id=? FOR UPDATE", activityId);
        var enrollment = db.find("SELECT id FROM enrollment WHERE activity_id=? AND volunteer_id=? FOR UPDATE", activityId, volunteerId);
        if (enrollment == null) {
            throw new ApiException(409, "请报名后再打卡");
        }
        long enrollmentId = Db.number(enrollment, "id");
        var existing = db.find("SELECT id,minutes,checked_at FROM checkin WHERE enrollment_id=? AND type=?", enrollmentId, type);
        if (existing != null) {
            return existing;
        }
        LocalDateTime now = Db.now();
        if (!"PUBLISHED".equals(activity.get("status")) || now.isBefore(Db.time(activity, "startAt")) || now.isAfter(Db.time(activity, "endAt"))) {
            throw new ApiException(409, "请在活动开放的时段内打卡");
        }
        BigDecimal lat = input.latitude();
        BigDecimal lng = input.longitude();
        double distance = meters(lat.doubleValue(), lng.doubleValue(), ((Number) activity.get("lat")).doubleValue(),
                ((Number) activity.get("lng")).doubleValue());
        if (distance > Db.number(activity, "radiusM")) {
            throw new ApiException(409, "请在集合地点的定位范围内打卡");
        }
        String file = input.text("fileId", 180, "打卡照片");
        media.requireOwned(file, userId);
        BigDecimal accuracy = input.fields().get("accuracy") == null ? null : input.decimal("accuracy", 0, 50000, "定位精度");
        int minutes = 0;
        if ("OUT".equals(type)) {
            var previous = db.find("SELECT checked_at FROM checkin WHERE enrollment_id=? AND type='IN'", enrollmentId);
            if (previous == null) {
                throw new ApiException(409, "请完成签到后再签退");
            }
            minutes = Math.toIntExact(Math.max(0, Duration.between(Db.time(previous, "checkedAt"), now).toMinutes()));
        }
        long id = db.insert("""
                INSERT INTO checkin (enrollment_id,activity_id,user_id,volunteer_id,type,checked_at,minutes,file_id,lat,lng,accuracy)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """, enrollmentId, activityId, userId, volunteerId, type, now, minutes, file, lat, lng, accuracy);
        if ("OUT".equals(type)) {
            addPoints(userId, volunteerId, servicePoints, "SERVICE", id);
        }
        return Map.of("id", id, "minutes", minutes, "checkedAt", now);
    }

    Object checkins(Long userId, String member) {
        if (userId == null) {
            return db.list(CHECKIN_SELECT + " ORDER BY c.id DESC LIMIT 500");
        }
        Long memberId = activeId(userId, member, null);
        long minutes = memberId == null ? 0
                : db.total("SELECT COALESCE(SUM(minutes),0) FROM checkin WHERE volunteer_id=? AND type='OUT'", memberId);
        var records = memberId == null ? List.<Map<String, Object>>of()
                : db.list(CHECKIN_SELECT + " WHERE c.volunteer_id=? ORDER BY c.id DESC LIMIT 500", memberId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("memberId", memberId == null ? 0L : memberId);
        result.put("totalMinutes", minutes);
        result.put("records", records);
        return result;
    }

    private void addPoints(long userId, Long volunteerId, int amount, String rule, long ref) {
        db.require("SELECT id FROM app_user WHERE id=? FOR UPDATE", userId);
        db.update("INSERT INTO point_log (user_id,volunteer_id,points,rule,reference_id,created_at) VALUES (?,?,?,?,?,?)",
                userId, volunteerId, amount, rule, ref, Db.now());
    }

    static LocalDate parseDate(String value) {
        return LocalDate.parse(value);
    }

    private static double meters(double lat, double lng, double destinationLat, double destinationLng) {
        double halfLat = Math.toRadians(destinationLat - lat) / 2;
        double halfLng = Math.toRadians(destinationLng - lng) / 2;
        double part = Math.pow(Math.sin(halfLat), 2) + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(destinationLat)) * Math.pow(Math.sin(halfLng), 2);
        return 6371000 * 2 * Math.asin(Math.sqrt(Math.min(1, part)));
    }
}
