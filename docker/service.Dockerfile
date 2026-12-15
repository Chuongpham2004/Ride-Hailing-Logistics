# syntax=docker/dockerfile:1.7
#
# Shared image for every Spring Boot service under services/<name>.
# Build from the repository root (the Maven reactor needs libs/ and the parent POM):
#
#   docker build -f docker/service.Dockerfile --build-arg SERVICE=trip-service -t rhl-trip-service .

ARG JAVA_VERSION=21

FROM maven:3.9-eclipse-temurin-${JAVA_VERSION} AS build
ARG SERVICE
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.m2 \
    test -n "${SERVICE}" || { echo "SERVICE build-arg is required" >&2; exit 1; } \
    && mvn -B -ntp -pl "services/${SERVICE}" -am package -DskipTests \
    && cp "services/${SERVICE}"/target/*.jar /workspace/app.jar

# Split the fat jar into layers so dependency layers stay cached between releases.
FROM eclipse-temurin:${JAVA_VERSION}-jre AS extract
WORKDIR /workspace
COPY --from=build /workspace/app.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

FROM eclipse-temurin:${JAVA_VERSION}-jre
RUN groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --no-create-home --shell /usr/sbin/nologin app
# The Ubuntu base ships /usr/bin/pebble, a Go service manager no package owns, so apt cannot patch
# it. The services never run it and its bundled Go stdlib fails the image scan
# (CVE-2026-78667, CVE-2026-78669, CVE-2026-97031).
RUN rm -f /usr/bin/pebble
# Take Ubuntu security fixes the base image does not have yet (e.g. CVE-2026-109518 in apt 3.2.0,
# fixed in 3.2.1ubuntu0.1), so a lagging base image does not fail the release image scan.
# Delivery passes a new OS_PATCH_RUN on every run: without it BuildKit reuses this layer from the
# GHA cache, and the image keeps whatever packages were current when the layer was first built
# (v0.30.1 shipped glibc 2.43-2ubuntu2.7 this way although 2ubuntu2.8 fixed CVE-2026-136270).
ARG OS_PATCH_RUN=local
RUN echo "OS patch run: ${OS_PATCH_RUN}" \
    && apt-get update \
    && apt-get upgrade -y --no-install-recommends \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=extract /workspace/extracted/dependencies/ ./
COPY --from=extract /workspace/extracted/spring-boot-loader/ ./
COPY --from=extract /workspace/extracted/snapshot-dependencies/ ./
COPY --from=extract /workspace/extracted/application/ ./
USER 10001:10001
# The json profile switches console logs to one ECS JSON object per line (common-logging's
# logback-spring.xml); override SPRING_PROFILES_ACTIVE to get plain text.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError" \
    TZ=UTC \
    SPRING_PROFILES_ACTIVE=json
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
