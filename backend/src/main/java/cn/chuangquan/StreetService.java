package cn.chuangquan;

import cn.chuangquan.media.MediaAssets;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
class StreetService {
    private static final Set<String> CONTENT_STATES = Set.of("DRAFT", "PUBLISHED");
    private static final DateTimeFormatter SHEET_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final Db db;
    private final CommunityService community;
    private final RewardsService rewards;
    private final MediaAssets media;

    StreetService(Db db, CommunityService community, RewardsService rewards, MediaAssets media) {
        this.db = db;
        this.community = community;
        this.rewards = rewards;
        this.media = media;
    }

    Map<String, Long> dashboard() {
        return Map.of(
                "reportCount", db.total("SELECT COUNT(*) FROM report"),
                "pendingReportCount", db.total("SELECT COUNT(*) FROM report WHERE status='SUBMITTED'"),
                "volunteerCount", db.total("SELECT COUNT(*) FROM volunteer WHERE status='APPROVED'"),
                "pendingVolunteerCount", db.total("SELECT COUNT(*) FROM volunteer WHERE status='PENDING'"),
                "activityCount", db.total("SELECT COUNT(*) FROM activity"),
                "totalMinutes", db.total("SELECT COALESCE(SUM(minutes),0) FROM checkin WHERE type='OUT'"),
                "pointsIssued", db.total("SELECT COALESCE(SUM(points),0) FROM point_log WHERE points>0"),
                "pendingRedemptionCount", db.total("SELECT COUNT(*) FROM redeem_order WHERE status='PENDING'")
        );
    }

    List<Map<String, Object>> publications(boolean article, boolean admin) {
        String table = article ? "article" : "notice";
        String where = admin ? "" : " WHERE status='PUBLISHED'";
        return db.list("SELECT * FROM " + table + where + " ORDER BY publish_at DESC,id DESC LIMIT 500");
    }

    Map<String, Object> savePublication(long adminId, Long id, boolean article, Input input) {
        String table = article ? "article" : "notice";
        String title = input.text("title", 120, "标题");
        String content = input.text("content", 12000, "正文");
        String status = input.choice("status", CONTENT_STATES, "发布状态");
        String cover = article ? input.optional("coverFileId", 180, "封面图片") : "";
        Map<String, Object> prior = id == null ? null : db.require("SELECT * FROM " + table + " WHERE id=? FOR UPDATE", id);
        if (!cover.isEmpty() && (prior == null || !cover.equals(prior.get("coverFileId")))) {
            media.requireAdminUpload(cover, adminId);
        }
        LocalDateTime publishAt = null;
        if ("PUBLISHED".equals(status)) {
            publishAt = prior == null || Db.time(prior, "publishAt") == null ? Db.now() : Db.time(prior, "publishAt");
        }
        if (id == null) {
            if (article) {
                id = db.insert("INSERT INTO article (title,content,status,publish_at,cover_file_id) VALUES (?,?,?,?,?)",
                        title, content, status, publishAt, cover.isEmpty() ? null : cover);
            } else {
                id = db.insert("INSERT INTO notice (title,content,status,publish_at) VALUES (?,?,?,?)", title, content, status, publishAt);
            }
        } else if (article) {
            db.update("UPDATE article SET title=?,content=?,status=?,publish_at=?,cover_file_id=? WHERE id=?",
                    title, content, status, publishAt, cover.isEmpty() ? null : cover, id);
        } else {
            db.update("UPDATE notice SET title=?,content=?,status=?,publish_at=? WHERE id=?", title, content, status, publishAt, id);
        }
        db.audit(adminId, (article ? "ARTICLE_" : "NOTICE_") + status, id);
        return db.require("SELECT * FROM " + table + " WHERE id=?", id);
    }

    byte[] export(long adminId, String kind) {
        Sheet sheet = switch (kind) {
            case "reports" -> new Sheet("问题上报", List.of("记录编号", "来源", "问题类别", "问题描述", "发生地点", "状态", "处理说明", "联系方式", "上报时间"),
                    community.reports(null, 5000).stream().map(row -> cells(row.get("id"), "VOLUNTEER".equals(row.get("source")) ? "志愿者" : "居民",
                            category(row.get("type")), row.get("description"), row.get("address"), state(row.get("status")), row.get("result"), row.get("phoneMasked"), row.get("createdAt"))).toList());
            case "volunteers" -> new Sheet("志愿者登记", List.of("登记编号", "志愿者编号", "姓名", "成员关系", "社区", "状态", "证件号（脱敏）", "联系方式", "登记时间"),
                    community.volunteersForAdmin(5000).stream().map(row -> cells(row.get("id"), row.get("volunteerNo"), maskName(row.get("realName")), row.get("relation"), row.get("community"),
                            state(row.get("status")), row.get("idCardMasked"), row.get("phoneMasked"), row.get("createdAt"))).toList());
            case "redeem-orders" -> new Sheet("兑换核销", List.of("兑换编号", "礼品", "人员编号", "积分", "状态", "申请时间", "办理时间"),
                    rewards.orders(null, 5000).stream().map(row -> cells(row.get("id"), row.get("rewardName"), row.get("userId"), row.get("points"),
                            state(row.get("status")), row.get("createdAt"), row.get("handledAt"))).toList());
            default -> throw new ApiException(404, "请选择有效的导出类型");
        };
        byte[] bytes = workbook(sheet, adminId);
        db.audit(adminId, "EXPORT_" + kind, null);
        return bytes;
    }

    private byte[] workbook(Sheet data, long adminId) {
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet(data.title());
            var banner = sheet.createRow(0).createCell(0);
            banner.setCellValue("创全街道工作台 · 脱敏导出 · 操作账号编号 " + adminId + " · " + SHEET_DATE.format(Db.now()));
            sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, data.headers().size() - 1));
            var header = sheet.createRow(1);
            var style = workbook.createCellStyle();
            var font = workbook.createFont();
            font.setBold(true);
            style.setFont(font);
            style.setFillForegroundColor(IndexedColors.LIGHT_CORNFLOWER_BLUE.getIndex());
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            for (int column = 0; column < data.headers().size(); column++) {
                var cell = header.createCell(column);
                cell.setCellStyle(style);
                cell.setCellValue(data.headers().get(column));
                sheet.setColumnWidth(column, 21 * 256);
            }
            for (int index = 0; index < data.rows().size(); index++) {
                var row = sheet.createRow(index + 2);
                List<String> values = data.rows().get(index);
                for (int column = 0; column < values.size(); column++) {
                    row.createCell(column).setCellValue(values.get(column));
                }
            }
            sheet.createFreezePane(0, 2);
            sheet.setAutoFilter(new CellRangeAddress(1, Math.max(2, data.rows().size() + 1), 0, data.headers().size() - 1));
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private static List<String> cells(Object... values) {
        var cells = new ArrayList<String>(values.length);
        for (Object value : values) {
            String text = value == null ? "" : (value instanceof LocalDateTime time ? SHEET_DATE.format(time) : String.valueOf(value));
            cells.add(text.replaceAll("(?<![0-9])(1[3-9][0-9])\\d{4}(\\d{4})(?![0-9])", "$1****$2"));
        }
        return cells;
    }

    private static String maskName(Object value) {
        String name = value == null ? "" : String.valueOf(value);
        return name.isEmpty() ? name : name.substring(0, name.offsetByCodePoints(0, 1)) + "*";
    }

    private static String category(Object value) {
        return switch (String.valueOf(value)) {
            case "ENVIRONMENT" -> "环境卫生";
            case "PARKING" -> "停车秩序";
            case "SAFETY" -> "安全隐患";
            default -> "其他事项";
        };
    }

    private static String state(Object value) {
        return switch (String.valueOf(value)) {
            case "SUBMITTED" -> "待受理";
            case "ACCEPTED" -> "处理中";
            case "REJECTED" -> "退回补充";
            case "DONE" -> "已办结";
            case "PENDING" -> "待办理";
            case "APPROVED" -> "已通过";
            case "VERIFIED" -> "已核销";
            case "CANCELLED" -> "已取消";
            default -> "";
        };
    }

    private record Sheet(String title, List<String> headers, List<List<String>> rows) {}
}
