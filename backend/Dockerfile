# 多阶段构建：服务器不装 JDK / Maven，构建阶段在本地或 CI 完成
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q clean package -DskipTests

# 运行阶段用 glibc 基础镜像：OpenCV 4.9 的 linux-x86_64 原生库不能在 Alpine(musl) 加载，
# 否则会静默降级到 AWT（没有透视矫正）。多出的镜像体积换功能确定性。
FROM eclipse-temurin:17-jre-jammy
WORKDIR /app
ENV TZ=Asia/Shanghai
# OpenCV 依赖 libgomp（并行）与 libGL（部分构建的动态符号）；headless 环境只装运行库
RUN apt-get update \
    && apt-get install -y --no-install-recommends libgomp1 libgl1 \
    && rm -rf /var/lib/apt/lists/*
ENV JAVA_OPTS="-Xms192m -Xmx384m -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=48m -Xss512k -XX:+ExitOnOutOfMemoryError"
COPY --from=build /build/target/biaojing.jar /app/app.jar
RUN mkdir -p /app/data/upload
EXPOSE 8084
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
