package cn.chuangquan;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class DemoData implements ApplicationRunner {
    private final Db db;
    private final AuthService auth;
    private final String mode;
    private final String scope;
    private final String adminName;
    private final String adminPassword;

    DemoData(Db db, AuthService auth, @Value("${app.auth.mode}") String mode, @Value("${app.scope}") String scope,
             @Value("${app.admin.username}") String adminName, @Value("${app.admin.password}") String adminPassword) {
        this.db = db;
        this.auth = auth;
        this.mode = mode;
        this.scope = scope;
        this.adminName = adminName;
        this.adminPassword = adminPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if ("cloud".equals(mode)) {
            if ("admin".equals(scope)) {
                if (adminName.isBlank() || adminName.length() > 80 || adminPassword.length() < 12 || adminPassword.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
                    throw new IllegalStateException("请配置后台管理员账号及 12 至 72 字节的初始密码");
                }
                admin(adminName, adminPassword, "ADMIN");
            }
            return;
        }
        admin(adminName, adminPassword.isBlank() ? "demo-admin-2026" : adminPassword, "ADMIN");
        admin("reviewer", "demo-review-2026", "REVIEWER");
        if (db.total("SELECT COUNT(*) FROM app_user WHERE identity_key='demo:volunteer'") > 0) {
            family();
            return;
        }
        var now = Db.now();
        long resident = db.insert("INSERT INTO app_user (identity_key,display_name,role) VALUES (?,?,?)", "demo:resident", "居民体验员", "RESIDENT");
        String phone = "19900000002";
        long volunteer = db.insert("INSERT INTO app_user (identity_key,display_name,role,phone_cipher,phone_masked) VALUES (?,?,?,?,?)",
                "demo:volunteer", "志愿者体验员", "VOLUNTEER", auth.sealPhone(phone), AuthService.mask(phone));
        long member = db.insert("INSERT INTO volunteer (user_id,real_name,community,status,volunteer_no,result,created_at) VALUES (?,?,?,?,?,?,?)",
                volunteer, "陈小禾", "向阳社区（演示）", "APPROVED", "CQ-DEMO-001", "登记资料已通过", now.minusDays(10));
        db.update("INSERT INTO point_log (user_id,volunteer_id,points,rule,reference_id,created_at) VALUES (?,?,?,?,?,?)",
                volunteer, member, 30, "DEMO", volunteer, now.minusDays(1));
        db.update("""
                INSERT INTO activity (title,type,description,start_at,end_at,address,lat,lng,radius_m,quota,status) VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """, "社区环境巡查（演示）", "ENVIRONMENT", "观察沿路公共卫生情况，记录发现的问题。", now.minusDays(1), now.plusDays(30),
                // 演示数据用大半径（50 km），真实活动由街道按实际点位半径创建
                "社区服务站（上海演示点）", 31.2304, 121.4737, 50000, 25, "PUBLISHED");
        db.update("""
                INSERT INTO activity (title,type,description,start_at,end_at,address,lat,lng,radius_m,quota,status) VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """, "文明停车巡查（演示）", "PARKING", "检查街面停车秩序，记录乱停车点位。", now.plusDays(1), now.plusDays(15),
                "社区服务站（上海演示点）", 31.2304, 121.4737, 50000, 20, "PUBLISHED");
        db.update("""
                INSERT INTO report (user_id,source,type,description,file_ids,lat,lng,address,status,result,created_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """, resident, "RESIDENT", "ENVIRONMENT", "社区宣传栏旁发现袋装垃圾。", "", 31.2304, 121.4737, "向阳社区宣传栏（演示）", "DONE", "已清理现场。", now.minusDays(1));
        db.update("""
                INSERT INTO reward (name,type,description,points,stock,per_user_limit,valid_until,status) VALUES (?,?,?,?,?,?,?,?)
                """, "便携帆布袋（演示）", "PHYSICAL", "兑换后在街道服务点出示核销码。", 10, 20, 2, now.plusDays(60), "ACTIVE");
        db.update("""
                INSERT INTO reward (name,type,description,points,stock,per_user_limit,valid_until,status) VALUES (?,?,?,?,?,?,?,?)
                """, "志愿纪念证书（演示）", "CERTIFICATE", "核销后由工作人员安排发放。", 20, 15, 1, now.plusDays(60), "ACTIVE");
        db.update("INSERT INTO notice (title,content,status,publish_at) VALUES (?,?,?,?)", "创全体验版开放试用",
                "欢迎参与文明巡查。请使用演示照片及演示资料走一遍登记、上报和兑换流程。", "PUBLISHED", now);
        db.update("INSERT INTO article (title,content,status,publish_at) VALUES (?,?,?,?)", "街巷巡查志愿服务记录（演示）",
                "志愿者走访社区公共空间，记录环境问题并协助街道完成处理。", "PUBLISHED", now);
        family();
    }

    private void admin(String username, String password, String role) {
        if (db.total("SELECT COUNT(*) FROM admin_user WHERE username=?", username) == 0) {
            db.update("INSERT INTO admin_user (username,password_hash,role,active) VALUES (?,?,?,TRUE)", username, auth.passwordHash(password), role);
        }
    }

    /** 给老演示库补齐实名资料，并补一个待审核的“子女”成员，方便演示切换。 */
    private void family() {
        var demo = db.find("SELECT id,user_id FROM volunteer WHERE volunteer_no='CQ-DEMO-001'");
        if (demo == null) {
            return;
        }
        if (db.find("SELECT id FROM volunteer WHERE id_card_cipher IS NULL AND id=?", demo.get("id")) != null) {
            fill(Db.number(demo, "id"), "陈小禾", "310101199003070019", "本人");
        }
        if (db.total("SELECT COUNT(*) FROM volunteer WHERE user_id=? AND relation='子女'", demo.get("userId")) == 0) {
            fill(db.insert("""
                    INSERT INTO volunteer (user_id,real_name,community,status,relation,created_at) VALUES (?,?,?,?,?,?)
                    """, demo.get("userId"), "陈小满", "向阳社区（演示）", "PENDING", "子女", Db.now()), "陈小满", "310101201203070013", "子女");
        }
    }

    private void fill(long id, String name, String idCard, String relation) {
        RealName real = RealName.parse(idCard);
        db.update("""
                UPDATE volunteer SET real_name=?,relation=?,id_card_cipher=?,id_card_masked=?,id_card_hash=?,
                       birth_date=?,gender=?,verify_status='VERIFIED',verify_method='DEMO',verified_at=? WHERE id=?
                """, name, relation, auth.seal(real.idCard()), RealName.mask(real.idCard()), auth.fingerprint(real.idCard()),
                real.birthDate(), real.gender(), Db.now(), id);
    }
}
