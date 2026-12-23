FROM eclipse-temurin:21-jdk AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN ./mvnw --batch-mode --quiet dependency:go-offline
COPY src src
RUN ./mvnw --batch-mode --quiet -DskipTests package \
	&& java -Djarmode=tools -jar target/*.jar extract --layers --destination extracted --application-filename app.jar

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --no-create-home luizshop
COPY --from=build /build/extracted/dependencies/ ./
COPY --from=build /build/extracted/spring-boot-loader/ ./
COPY --from=build /build/extracted/snapshot-dependencies/ ./
COPY --from=build /build/extracted/application/ ./

# Sobe a aplicação uma vez, sem banco, para gravar as classes carregadas (CDS) e
# acelerar o início. O GC deve ser o mesmo da execução. O segredo só vale neste passo.
RUN JWT_SECRET=$(head -c 32 /dev/urandom | base64) java -XX:+UseSerialGC -XX:ArchiveClassesAtExit=app.jsa \
	-Dspring.context.exit=onRefresh \
	-Dspring.flyway.enabled=false \
	-Dspring.jpa.hibernate.ddl-auto=none \
	-Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
	-Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect \
	-jar app.jar

USER luizshop
EXPOSE 8080
# Limites para uma instância de 512 MB com pouca CPU.
ENV JAVA_TOOL_OPTIONS="-XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:MaxRAMPercentage=45 -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=48m -Xss512k -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-XX:SharedArchiveFile=app.jsa", "-jar", "app.jar"]
