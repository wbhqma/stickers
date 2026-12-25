FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY src src
RUN mvn -B package

FROM eclipse-temurin:21-jre-noble
RUN apt-get update && apt-get install -y --no-install-recommends python3-venv ca-certificates && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY requirements.txt moderate.py text_policy.py seed.py ./
RUN python3 -m venv /opt/review && /opt/review/bin/pip install --no-cache-dir -r requirements.txt && /opt/review/bin/python moderate.py --setup
COPY --from=build /src/target/stickers-0.0.1-SNAPSHOT.jar app.jar
COPY samples samples
RUN useradd -u 10001 -m island && mkdir -p /data /app/runtime && chown island /data /app/runtime
ENV BIND_ADDRESS=0.0.0.0 REVIEW_PYTHON=/opt/review/bin/python
USER island
VOLUME /data
EXPOSE 8096
ENTRYPOINT ["java","-jar","app.jar","--spring.datasource.url=jdbc:sqlite:/data/gallery.db?foreign_keys=true&busy_timeout=5000","--gallery.storage=/data/uploads"]
