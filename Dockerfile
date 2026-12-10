FROM eclipse-temurin:17-jdk AS build
WORKDIR /app
COPY src/ src/
RUN javac --release 17 -encoding UTF-8 -d build src/storysprout/*.java

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/build/ build/
COPY web/ web/
ENV PORT=10000
EXPOSE 10000
CMD ["java", "-Djava.awt.headless=true", "-Dfile.encoding=UTF-8", "-cp", "build", "storysprout.Main", "--web"]
