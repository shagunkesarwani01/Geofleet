# Stage 1: Build JAR using Maven & JDK 21
FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder
WORKDIR /build
COPY pom.xml .
RUN mvn dependency:go-offline -B
COPY src ./src
RUN mvn clean package -DskipTests -B

# Stage 2: Lightweight JRE 21 Runtime
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S geofleet && adduser -S geofleet -G geofleet \
    && mkdir -p /app/uploads \
    && chown -R geofleet:geofleet /app
COPY --from=builder --chown=geofleet:geofleet /build/target/*.jar app.jar
USER geofleet
EXPOSE 8080
ENV JAVA_OPTS="-Xms256m -Xmx512m -XX:+UseG1GC -Duser.timezone=Asia/Kolkata"
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]