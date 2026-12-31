# Production image for Render (and any Docker host).
# Build context is the repository root; the Spring Boot app lives in backend/.

FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY backend/pom.xml .
RUN mvn -q -B -DskipTests dependency:go-offline
COPY backend/src ./src
RUN mvn -q -B -DskipTests package \
    && cp target/invoice-backend-*.jar /build/app.jar

FROM eclipse-temurin:21-jre
WORKDIR /app

# libtesseract-dev provides the unversioned libtesseract.so that tess4j (JNA) loads.
RUN apt-get update && apt-get install -y --no-install-recommends \
        tesseract-ocr \
        tesseract-ocr-eng \
        libtesseract-dev \
        libleptonica-dev \
        fontconfig \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --create-home --uid 10001 app \
    && mkdir -p /app/data/storage \
    && chown -R app:app /app

COPY --from=build /build/app.jar /app/app.jar
COPY scripts/docker-entrypoint.sh /app/docker-entrypoint.sh
RUN chmod 0755 /app/docker-entrypoint.sh

ENV PORT=8080 \
    OCR_ENGINE=tesseract \
    TESSDATA_PREFIX=/usr/share/tesseract-ocr/5/tessdata \
    STORAGE_MODE=local \
    STORAGE_LOCAL_DIR=/app/data/storage \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC -Djava.awt.headless=true"

USER app
EXPOSE 8080
ENTRYPOINT ["/app/docker-entrypoint.sh"]
