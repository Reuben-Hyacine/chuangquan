package cn.chuangquan;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
class RewardsService {
    private static final Set<String> TYPES = Set.of("PHYSICAL", "CERTIFICATE", "SERVICE");
    private static final Set<String> STATUSES = Set.of("ACTIVE", "INACTIVE");
    private static final String REWARD_SELECT = """
            SELECT r.*,r.stock-(SELECT COUNT(*) FROM redeem_order o WHERE o.reward_id=r.id AND o.status='PENDING') AS available_stock
            FROM reward r
            """;
    private static final String ORDERS = """
            SELECT o.id,o.reward_id,o.user_id,o.reward_name,o.points,o.redeem_code,o.status,o.created_at,o.handled_at,u.display_name
            FROM redeem_order o JOIN app_user u ON u.id=o.user_id
            """;
    private static final String POINTS = """
            SELECT p.id,p.user_id,p.volunteer_id,p.points,p.rule,p.reference_id,p.created_at,u.display_name
            FROM point_log p JOIN app_user u ON u.id=p.user_id
            """;
    private final Db db;
    private final SecureRandom random = new SecureRandom();

    RewardsService(Db db) {
        this.db = db;
    }

    Object points(Long userId) {
        if (userId == null) {
            return db.list(POINTS + " ORDER BY p.id DESC LIMIT 500");
        }
        var account = db.require("""
                SELECT COALESCE((SELECT SUM(points) FROM point_log WHERE user_id=?),0) AS balance,
                       COALESCE((SELECT SUM(points) FROM redeem_order WHERE user_id=? AND status='PENDING'),0) AS held
                """, userId, userId);
        long balance = Db.number(account, "balance");
        var records = db.list(POINTS + " WHERE p.user_id=? ORDER BY p.id DESC LIMIT 500", userId);
        var members = db.list("""
                SELECT v.id,v.real_name,v.relation,v.status,v.volunteer_no,v.avatar_file_id,
                       COALESCE((SELECT SUM(c.minutes) FROM checkin c WHERE c.volunteer_id=v.id AND c.type='OUT'),0) AS total_minutes,
                       COALESCE((SELECT COUNT(DISTINCT c.activity_id) FROM checkin c WHERE c.volunteer_id=v.id),0) AS activity_count,
                       COALESCE((SELECT SUM(p.points) FROM point_log p WHERE p.volunteer_id=v.id),0) AS total_points
                  FROM volunteer v WHERE v.user_id=? ORDER BY v.id
                """, userId);
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("balance", balance);
        result.put("available", balance - Db.number(account, "held"));
        result.put("records", records);
        result.put("members", members);
        return result;
    }

    private long balance(long userId) {
        return db.total("SELECT COALESCE(SUM(points),0) FROM point_log WHERE user_id=?", userId);
    }

    private long heldPoints(long userId) {
        return db.total("SELECT COALESCE(SUM(points),0) FROM redeem_order WHERE user_id=? AND status='PENDING'", userId);
    }

    List<Map<String, Object>> rewards(boolean admin) {
        if (admin) {
            return db.list(REWARD_SELECT + " ORDER BY r.id DESC LIMIT 500");
        }
        return db.list(REWARD_SELECT + " WHERE r.status='ACTIVE' AND (r.valid_until IS NULL OR r.valid_until>=?) ORDER BY r.id DESC LIMIT 500", Db.now())
                .stream().map(this::appStock).toList();
    }

    Map<String, Object> reward(long id) {
        return appStock(db.require(REWARD_SELECT + " WHERE r.id=? AND r.status='ACTIVE' AND (r.valid_until IS NULL OR r.valid_until>=?)", id, Db.now()));
    }

    private Map<String, Object> appStock(Map<String, Object> row) {
        row.put("stock", row.get("availableStock"));
        return row;
    }

    Map<String, Object> saveReward(long adminId, Long id, Input input) {
        String name = input.text("name", 120, "礼品名称");
        String type = input.choice("type", TYPES, "礼品类型");
        String description = input.optional("description", 2000, "礼品说明");
        int points = input.integer("points", 1, 1_000_000, "兑换积分");
        int stock = input.integer("stock", 0, 1_000_000, "总库存");
        int limit = input.integer("perUserLimit", 1, 10_000, "每人限兑");
        var validUntil = input.time("validUntil", "截止时间", false);
        String status = input.choice("status", STATUSES, "礼品状态");
        if (id == null) {
            id = db.insert("""
                    INSERT INTO reward (name,type,description,points,stock,per_user_limit,valid_until,status) VALUES (?,?,?,?,?,?,?,?)
                    """, name, type, description, points, stock, limit, validUntil, status);
        } else {
            db.require("SELECT id FROM reward WHERE id=? FOR UPDATE", id);
            if (stock < heldStock(id)) {
                throw new ApiException(409, "请保留待核销订单对应的库存");
            }
            db.update("""
                    UPDATE reward SET name=?,type=?,description=?,points=?,stock=?,per_user_limit=?,valid_until=?,status=? WHERE id=?
                    """, name, type, description, points, stock, limit, validUntil, status, id);
        }
        db.audit(adminId, "REWARD_SAVE", id);
        return db.require(REWARD_SELECT + " WHERE r.id=?", id);
    }

    List<Map<String, Object>> orders(Long userId, int limit) {
        if (userId == null) {
            return db.list(ORDERS + " ORDER BY o.id DESC LIMIT ?", limit);
        }
        return db.list(ORDERS + " WHERE o.user_id=? ORDER BY o.id DESC LIMIT ?", userId, limit);
    }

    Map<String, Object> redeem(long userId, long rewardId, String requestKey) {
        var user = db.require("SELECT role FROM app_user WHERE id=? FOR UPDATE", userId);
        if (!"VOLUNTEER".equals(user.get("role"))) {
            throw new ApiException(403, "请完成志愿者登记后兑换礼品");
        }
        if (requestKey != null) {
            var previous = db.find(ORDERS + " WHERE o.user_id=? AND o.request_key=?", userId, requestKey);
            if (previous != null) {
                if (rewardId != Db.number(previous, "rewardId")) {
                    throw new ApiException(409, "请从礼品页面重新提交兑换");
                }
                return previous;
            }
        }
        var reward = db.require("SELECT * FROM reward WHERE id=? FOR UPDATE", rewardId);
        var expiration = Db.time(reward, "validUntil");
        if (!"ACTIVE".equals(reward.get("status")) || expiration != null && expiration.isBefore(Db.now())) {
            throw new ApiException(409, "请选择可兑换的礼品");
        }
        long claimed = db.total("SELECT COUNT(*) FROM redeem_order WHERE reward_id=? AND user_id=? AND status IN ('PENDING','VERIFIED')", rewardId, userId);
        if (claimed >= Db.number(reward, "perUserLimit")) {
            throw new ApiException(409, "此礼品的个人兑换名额已用完");
        }
        if (Db.number(reward, "stock") <= heldStock(rewardId)) {
            throw new ApiException(409, "当前库存已约满，请选择其他礼品");
        }
        long price = Db.number(reward, "points");
        if (balance(userId) - heldPoints(userId) < price) {
            throw new ApiException(409, "请积累足够的可用积分后兑换");
        }
        for (int attempt = 0; attempt < 8; attempt++) {
            String code = String.format(java.util.Locale.ROOT, "%06d", random.nextInt(1_000_000));
            try {
                long id = db.insert("""
                        INSERT INTO redeem_order (user_id,reward_id,reward_name,points,redeem_code,request_key,status,created_at)
                        VALUES (?,?,?,?,?,?,?,?)
                        """, userId, rewardId, reward.get("name"), price, code, requestKey, "PENDING", Db.now());
                return db.require(ORDERS + " WHERE o.id=?", id);
            } catch (DuplicateKeyException error) {
                // 核销码碰撞后继续分配。
            }
        }
        throw new ApiException(503, "请重试生成核销码");
    }

    Map<String, Object> settle(long adminId, long id, boolean verify, String code) {
        var existing = db.require("SELECT user_id,reward_id FROM redeem_order WHERE id=?", id);
        long userId = Db.number(existing, "userId");
        long rewardId = Db.number(existing, "rewardId");
        db.require("SELECT id FROM app_user WHERE id=? FOR UPDATE", userId);
        db.require("SELECT id FROM reward WHERE id=? FOR UPDATE", rewardId);
        var order = db.require("SELECT * FROM redeem_order WHERE id=? FOR UPDATE", id);
        if (verify && !order.get("redeemCode").equals(code)) {
            throw new ApiException(400, "请核对礼品兑换码");
        }
        String status = verify ? "VERIFIED" : "CANCELLED";
        if (!status.equals(order.get("status"))) {
            if (!"PENDING".equals(order.get("status"))) {
                throw new ApiException(409, "请刷新并选择待办理的兑换单");
            }
            if (verify) {
                db.update("UPDATE reward SET stock=stock-1 WHERE id=?", rewardId);
                db.update("INSERT INTO point_log (user_id,points,rule,reference_id,created_at) VALUES (?,?,?,?,?)",
                        userId, -Db.number(order, "points"), "REDEEM", id, Db.now());
            }
            db.update("UPDATE redeem_order SET status=?,handled_at=?,handled_by=? WHERE id=?", status, Db.now(), adminId, id);
            db.audit(adminId, "REDEEM_" + status, id);
        }
        return db.require(ORDERS + " WHERE o.id=?", id);
    }

    private long heldStock(long rewardId) {
        return db.total("SELECT COUNT(*) FROM redeem_order WHERE reward_id=? AND status='PENDING'", rewardId);
    }
}
