FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY src src
COPY scripts scripts
COPY pom.xml .
RUN bash scripts/dependencies.sh && bash scripts/build.sh
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/build/netpulse.jar /app/netpulse.jar
COPY --from=build /app/build/lib /app/lib
COPY netpulse.properties /app/netpulse.properties
RUN mkdir -p /app/data && chown -R 10001:10001 /app
USER 10001:10001
ENTRYPOINT ["java", "--add-modules", "jdk.httpserver", "-cp", "/app/netpulse.jar:/app/lib/*", "netpulse.Main"]
