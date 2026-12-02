# Test-runner image: JDK 21 + Maven + the framework itself.
# Runs the suite against a Grid endpoint provided via SE_GRID_URL.
#
#   docker build -t selenium4-enterprise:local .
#   docker run --rm --network grid_default \
#     -e SE_GRID_URL=http://router:4444 \
#     -e MAVEN_OPTS="-Dtarget=grid" \
#     selenium4-enterprise:local
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B test-compile

FROM maven:3.9-eclipse-temurin-21
WORKDIR /app
COPY --from=build /app .
ENV SE_GRID_URL=http://localhost:4444
CMD ["mvn", "-B", "test", "-P", "grid"]
