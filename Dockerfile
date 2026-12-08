# Backend (Spring Boot) para o Railway. Fica na raiz do repositório para o Railway
# encontrar sozinho, sem precisar configurar "Root Directory". O frontend vai para a Vercel.

# ---------- build: compila o jar com Maven + JDK 17
FROM maven:3.10.0-eclipse-temurin-27 AS build
WORKDIR /app
COPY backend/pom.xml .
RUN mvn -B -q dependency:go-offline
COPY backend/src ./src
RUN mvn -B -q package -DskipTests

# ---------- runtime: só o JRE 17 e o jar
FROM eclipse-temurin:17-jre
WORKDIR /app
RUN useradd --system --uid 1001 app && mkdir -p /data/anexos && chown -R app /data
COPY --from=build /app/target/*.jar app.jar
USER app
# fotos das solicitações (no Railway, monte um Volume em /data para não perder os arquivos a cada deploy)
ENV ANEXOS_DIR=/data/anexos
# usa até 75% da memória do contêiner; o Railway informa a porta em $PORT
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -Duser.timezone=America/Sao_Paulo"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
