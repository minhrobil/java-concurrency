# Dùng JDK 21 thay vì JRE để có tool chẩn đoán như jcmd/jmap khi cần heap dump/thread dump.
# Dùng fully-qualified image để Podman trong WSL không bị lỗi short-name registry alias.
FROM docker.io/library/eclipse-temurin:21-jdk

WORKDIR /app
# Copy jar đã build từ `mvn clean package` vào image (bắt buộc build jar trước khi build image này)
COPY target/concurrency-lab-1.0.0.jar app.jar

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
