FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /source
COPY pom.xml .
COPY src/main src/main
# 旧源码包的时间戳为 0，Maven 会跳过未过滤的模板和 XML。仅修正构建副本。
RUN find src/main/resources -type f -exec touch {} +
RUN mvn -B -ntp -Dmaven.test.skip=true package
# 从最终 JAR 校验资源，避免镜像构建成功后才发现 Spring 无法初始化。
RUN set -eu; \
    jar tf target/DocTrace-backend-*.jar > /tmp/jar-entries; \
    cd src/main/resources; \
    test -s mappers/assistant/AssistantSessionContextMapper.xml; \
    test -s prompts/qa/system.st; \
    find prompts mappers -type f -print > /tmp/required-resources; \
    printf '%s\n' logback-spring.xml application.yml application-dev.yml >> /tmp/required-resources; \
    while IFS= read -r path; do \
        grep -Fxq "BOOT-INF/classes/$path" /tmp/jar-entries || { echo "JAR 缺少资源: $path" >&2; exit 1; }; \
    done < /tmp/required-resources

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/* \
    && mkdir -p /app/logs && chown 10001:10001 /app/logs
WORKDIR /app
COPY --from=build /source/target/DocTrace-backend-*.jar app.jar
USER 10001:10001
ENTRYPOINT ["java","-Dfile.encoding=UTF-8","-jar","app.jar"]
