# =============================================================
# OntoMind Server - Java Backend Dockerfile
# Multi-stage build: Maven compile -> JRE runtime
# Target: Linux x86_64 + Ubuntu 24.04
# =============================================================

# ---- Stage 1: Maven Build ----
FROM maven:3.9-eclipse-temurin-17-alpine AS builder

WORKDIR /build

# Copy pom.xml first for layer caching
COPY pom.xml .

# Configure Maven mirror for China (remove if not needed)
RUN sed -i '/<mirrors>/a\
    <mirror>\
        <id>aliyunmaven</id>\
        <mirrorOf>*</mirrorOf>\
        <name>Aliyun Maven Mirror</name>\
        <url>https://maven.aliyun.com/repository/public</url>\
    </mirror>' /usr/share/maven/conf/settings.xml

# Download dependencies (cached layer)
RUN mvn dependency:resolve -B

# Copy source and build
COPY src ./src
RUN mvn package -DskipTests -Dmaven.test.skip=true -B

# ---- Stage 2: JRE Runtime ----
FROM eclipse-temurin:17-jre-alpine

LABEL maintainer="OntoMind Team"
LABEL description="OntoMind Platform - Java Backend"
LABEL version="1.0.0"

# Install required packages including su-exec for privilege dropping
# postgresql-client: provides pg_dump and psql for database backup/restore
# redis: provides redis-cli for Redis backup
RUN apk add --no-cache curl tzdata su-exec postgresql-client redis && \
    cp /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone && \
    apk del tzdata

# Create non-root user
RUN addgroup -S ontomind && adduser -S ontomind -G ontomind

WORKDIR /app

# Copy JAR from builder
COPY --from=builder /build/target/*.jar app.jar

# Create directories for logs, temp, and Fuseki TDB2 storage
RUN mkdir -p /app/logs /app/tmp /app/tdb2 /app/storage && \
    chown -R ontomind:ontomind /app

# Copy entrypoint script
COPY docker-entrypoint.sh /app/docker-entrypoint.sh
RUN chmod +x /app/docker-entrypoint.sh

# JVM Parameters
ENV JAVA_OPTS="-Xms512m -Xmx2048m -XX:+UseG1GC -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/app/logs/"
ENV TZ=Asia/Shanghai

# Health Check
HEALTHCHECK --interval=30s --timeout=10s --retries=3 --start-period=90s \
    CMD curl -f http://localhost:8080/actuator/health || exit 1

EXPOSE 8080

ENTRYPOINT ["/app/docker-entrypoint.sh"]
