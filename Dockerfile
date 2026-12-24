# Packages a jar that has already been built and tested: .\mvnw.cmd clean package, then docker build.

FROM eclipse-temurin:25-jre AS layers
WORKDIR /build
COPY target/*.jar app.jar
# Splits the jar, so that the libraries, which rarely change, get a layer Docker can reuse.
RUN java -Djarmode=tools -jar app.jar extract --layers --destination extracted

FROM eclipse-temurin:25-jre
WORKDIR /app
# If someone breaks into the app, they are not root inside the container.
RUN useradd --system --no-create-home app
COPY --from=layers /build/extracted/dependencies/ ./
COPY --from=layers /build/extracted/spring-boot-loader/ ./
COPY --from=layers /build/extracted/snapshot-dependencies/ ./
COPY --from=layers /build/extracted/application/ ./
USER app

# The Git commit this image was built from. The pipeline uses it to check what is running.
ARG VERSION=local
ENV APP_VERSION=$VERSION

# The hosting provider handles HTTPS and passes requests on as HTTP. This lets the app know that the
# visitor used HTTPS, so that it tells browsers to always do so.
ENV SERVER_FORWARDHEADERSSTRATEGY=native
# One JSON object per log line, so that logs can be searched by field.
ENV LOGGING_STRUCTURED_FORMAT_CONSOLE=logstash

# Sized for a small server with 512 MB of memory.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=50", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-jar", "app.jar"]
