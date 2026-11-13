# Build stage: compile and lay out the app with its dependencies (installDist, not a fat jar).
FROM gradle:8.11.1-jdk21 AS build
WORKDIR /src
COPY . .
RUN gradle installDist --no-daemon -q

# Runtime stage: small JRE image that just runs the start script.
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/build/install/smartgarage-backend/ /app/
# Render (and most hosts) inject PORT; Config.kt reads it. 8080 is the local default.
ENV PORT=8080
EXPOSE 8080
CMD ["/app/bin/smartgarage-backend"]
