FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY src src
COPY scripts scripts
RUN bash scripts/build.sh
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/build/netpulse.jar /app/netpulse.jar
COPY netpulse.properties /app/netpulse.properties
RUN mkdir -p /app/data && chown -R 10001:10001 /app
USER 10001:10001
ENTRYPOINT ["java", "--add-modules", "jdk.httpserver", "-jar", "/app/netpulse.jar"]
