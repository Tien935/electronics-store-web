FROM eclipse-temurin:21-jdk
WORKDIR /srv
COPY app ./app
COPY data/phones_spec.json ./data/phones_spec.json
RUN find app -name "*.java" > sources.txt \
    && javac -encoding UTF-8 -d out @sources.txt \
    && rm sources.txt
EXPOSE 8085
CMD ["java", "-Dfile.encoding=UTF-8", "-cp", "out", "app.main"]
