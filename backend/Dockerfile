# 创全志愿服务平台后端镜像（同时托管接口与街道后台静态页）
# 构建上下文必须是仓库根目录：
#   docker build -f backend/Dockerfile -t chuangquan-backend .
# 微信云托管「从代码构建」时把 Dockerfile 路径填 backend/Dockerfile，构建目录填仓库根。

# ---------- 构建阶段 ----------
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

# 先只拷 pom，利用层缓存下载依赖；国内构建可传 --build-arg MAVEN_MIRROR=https://maven.aliyun.com/repository/public
ARG MAVEN_MIRROR=
COPY backend/pom.xml backend/pom.xml
RUN if [ -n "$MAVEN_MIRROR" ]; then \
      mkdir -p /root/.m2 && \
      printf '<settings><mirrors><mirror><id>mirror</id><mirrorOf>*</mirrorOf><url>%s</url></mirror></mirrors></settings>' "$MAVEN_MIRROR" > /root/.m2/settings.xml; \
    fi; \
    mvn -B -q -f backend/pom.xml dependency:go-offline || true

COPY admin/dist admin/dist
COPY backend/src backend/src
RUN mvn -B -f backend/pom.xml -Pembedded-admin -DskipTests package

# ---------- 运行阶段 ----------
FROM eclipse-temurin:17-jre

ENV TZ=Asia/Shanghai \
    PORT=8080 \
    SERVER_ADDRESS=0.0.0.0 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -Djava.security.egd=file:/dev/./urandom"

WORKDIR /app
RUN useradd --create-home --uid 1001 app \
    && mkdir -p /app/data/media \
    && chown -R app:app /app

# jar 版本号变化时不用改 Dockerfile
COPY --from=build /build/backend/target/chuangquan-backend-*.jar /app/app.jar
RUN chown app:app /app/app.jar

USER app
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
