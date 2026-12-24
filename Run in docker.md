# Run in docker

## Create layers.xml
place it in src/main/resources

## Configue pom.xml
```aiignore
<build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
                <configuration>
                    <mainClass>${start.class}</mainClass>
                    <layout>JAR</layout>
                    <layers>
                        <enabled>true</enabled>
                        <configuration>${project.basedir}/src/main/resources/layers.xml</configuration>
                    </layers>
                </configuration>
                <executions>
                    <execution>
                        <goals>
                            <goal>repackage</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
        </plugins>
</build>
```
## Create the Dockerfile
```aiignore
# Perform the extraction in a separate builder container
FROM bellsoft/liberica-openjre-debian:25-cds AS builder
WORKDIR /builder

ARG JAR_FILE=target/*.jar

COPY ${JAR_FILE} application.jar

RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

FROM bellsoft/liberica-openjre-debian:25-cds
WORKDIR /application

COPY --from=builder /builder/extracted/dependencies/ ./
COPY --from=builder /builder/extracted/spring-boot-loader/ ./
COPY --from=builder /builder/extracted/snapshot-dependencies/ ./
COPY --from=builder /builder/extracted/application/ ./
COPY --from=builder /builder/application.jar ./application.jar

# Execute the AOT cache training run
RUN java -XX:AOTCacheOutput=app.aot -Dspring.context.exit=onRefresh -jar application.jar --spring.profiles.active=docker --spring.datasource.url=jdbc:postgresql://host.docker.internal:15432/auth
ENV SPRING_PROFILES_ACTIVE=docker
ENTRYPOINT ["java", "-XX:AOTCache=app.aot", "-jar", "application.jar"]
```
## Package the JAR
```aiignore
.\mvnw.cmd clean package spring-boot:repackage
```

## Build docker image
```aiignore
docker build . -t authorization:1.0 |Out-File build_docker_img_results.txt
```

## Create a network in the docker
```aiignore
docker network create medilog-network  
docker network ls
docker network inspect medilog-network
```

## Run a container with the image within the medilog-network
```aiignore
docker run -d --name auth-server --network medilog-network --network-alias auth-server -p 9000:9000 authorization:1.0
```

## Connect to postgres container to the medilog-network
```aiignore
docker network connect medilog-network postgres
```