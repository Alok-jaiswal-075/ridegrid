# One runtime image for every RideGrid service. The jar is built on the host first (`make build`),
# so this image only unpacks it; compose passes the module:
#   docker build -f deploy/docker/service.Dockerfile --build-arg MODULE=services/trip-service .
ARG JAVA_IMAGE=eclipse-temurin:25-jre-alpine

# Unpack the Boot jar into layers. Dependencies change rarely and the application often,
# so separate layers let a rebuild reuse everything but the last one.
FROM ${JAVA_IMAGE} AS layers
ARG MODULE
WORKDIR /build
COPY ${MODULE}/target/*.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

FROM ${JAVA_IMAGE}
RUN addgroup -S ridegrid && adduser -S -G ridegrid ridegrid
WORKDIR /app
COPY --from=layers /build/extracted/dependencies/ ./
COPY --from=layers /build/extracted/spring-boot-loader/ ./
COPY --from=layers /build/extracted/snapshot-dependencies/ ./
COPY --from=layers /build/extracted/application/ ./
USER ridegrid
# Size the heap from the container's memory limit, and exit on OOM so compose restarts the service
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
