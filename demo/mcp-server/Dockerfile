# syntax=docker/dockerfile:1

# The build context has no Maven wrapper, so this uses the official Maven image.
FROM maven:3.10.2-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY src/main src/main
RUN mvn -B -q package -Dmaven.test.skip=true

FROM eclipse-temurin:21.0.13.1_2-jre-noble
RUN groupadd --system --gid 10001 demo \
	&& useradd --system --uid 10001 --gid demo --no-create-home --shell /usr/sbin/nologin demo \
	&& install -d -o demo -g demo /data
WORKDIR /app
COPY --from=build /build/target/lib lib
COPY --from=build /build/target/demo-mcp-server.jar ./
USER 10001:10001
VOLUME /data
EXPOSE 8090
# Checks that the port accepts connections.
HEALTHCHECK --interval=10s --timeout=5s --start-period=30s --start-interval=2s --retries=5 \
	CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8090"]
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=50.0", "-jar", "demo-mcp-server.jar"]
