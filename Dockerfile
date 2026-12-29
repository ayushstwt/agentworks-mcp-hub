# syntax=docker/dockerfile:1

# The Maven image already contains Maven. The wrapper would download it on every build, without a retry.
# Keep the version equal to .mvn/wrapper/maven-wrapper.properties.
FROM maven:3.10.2-eclipse-temurin-21 AS build
WORKDIR /build

# Dependencies change rarely, so they get a layer of their own.
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline

COPY src/main src/main
RUN mvn -B -q package -Dmaven.test.skip=true \
	&& cp target/mcp-hub-*.jar app.jar \
	&& java -Djarmode=tools -jar app.jar extract --layers --destination extracted

FROM eclipse-temurin:21.0.13.1_2-jre-noble

RUN groupadd --system --gid 10001 mcphub \
	&& useradd --system --uid 10001 --gid mcphub --no-create-home --shell /usr/sbin/nologin mcphub

WORKDIR /app
COPY --from=build /build/extracted/dependencies/ ./
COPY --from=build /build/extracted/spring-boot-loader/ ./
COPY --from=build /build/extracted/snapshot-dependencies/ ./
COPY --from=build /build/extracted/application/ ./

# Memory follows the limit of the container. Set JDK_JAVA_OPTIONS to replace these options.
ENV JDK_JAVA_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError" \
	SPRING_DOCKER_COMPOSE_ENABLED=false

USER 10001:10001
EXPOSE 8080

# wget is part of the base image. It fails if the status is not 200.
HEALTHCHECK --interval=10s --timeout=5s --start-period=90s --start-interval=2s --retries=5 \
	CMD ["wget", "-q", "-O", "/dev/null", "http://127.0.0.1:8080/actuator/health"]

ENTRYPOINT ["java", "-jar", "app.jar"]
