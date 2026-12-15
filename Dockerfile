# ---------- Étape 1 : compilation du war ----------
# Le war ne dépend pas du processeur : compiler sur celui du poste, même pour une image amd64
FROM --platform=$BUILDPLATFORM eclipse-temurin:17-jdk AS build
WORKDIR /build

# Dépendances d'abord (mises en cache tant que le pom ne change pas)
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw -q -B dependency:go-offline

# Sources
COPY src src
RUN ./mvnw -q -B clean package -DskipTests

# ---------- Étape 2 : exécution ----------
FROM eclipse-temurin:17-jre
WORKDIR /app

# Fuseau horaire de Madagascar (dates des documents, numérotation annuelle)
ENV TZ=Indian/Antananarivo

RUN groupadd --system tantana && useradd --system --gid tantana tantana \
    && mkdir -p /app/logs && chown -R tantana:tantana /app

COPY --from=build --chown=tantana:tantana /build/target/tantana.war /app/tantana.war

USER tantana
EXPOSE 8080

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/tantana.war"]
