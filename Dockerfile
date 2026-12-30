FROM eclipse-temurin:17-jdk-jammy AS build
WORKDIR /app

COPY lib ./lib
COPY src ./src

RUN mkdir -p out \
    && find src -name "*.java" > sources.txt \
    && javac -encoding UTF-8 -cp "lib/*" -d out @sources.txt \
    && rm -f sources.txt

FROM eclipse-temurin:17-jre-jammy AS runtime
WORKDIR /app

COPY --from=build /app/out ./out
COPY lib ./lib
COPY web ./web

RUN mkdir -p /app/data

ENV EBGS_HOST=0.0.0.0 \
    EBGS_DB_PATH=/app/data/ebgs.db

EXPOSE 8080

CMD ["java", "-cp", "/app/out:/app/lib/*", "web.WebServer"]
