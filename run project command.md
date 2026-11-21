# How to launch this server

## Step 1
### Change to the right directory
```aiignore
cd C:\Users\Dunca\Desktop\CodesAndScripts\IDEAProjects\authorization-server
``` 

## Step 2
Launch the project with the right .yml files.
<p>Apply the application.yml and application-debug.yml</p>

```aiignore
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--spring.profiles.active=debug"
```

For Presentation at NCI Mayor Campus, apply the application.yml and application-release.yml

```aiignore
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--spring.profiles.active=release"
```