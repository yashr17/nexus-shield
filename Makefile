# Makefile to make your life easier

# Define the path to the compose file once
COMPOSE_FILE := docker/docker-compose.yml

# Cross-platform Maven wrapper
ifeq ($(OS),Windows_NT)
	MVN := .\mvnw.cmd
else
	MVN := ./mvnw
endif

# Helper to run docker-compose commands with the correct file path
DC := docker-compose -f $(COMPOSE_FILE)

.PHONY: up down restart logs ps clean build-all status clean-data clean-install redis pg

# Start the infrastructure in the background
up:
	$(DC) up -d

# Stop and remove containers
down:
	$(DC) down

# Restart the infrastructure
restart:
	$(DC) restart

# Follow the logs of all containers
logs:
	$(DC) logs -f

# Check status of containers
status:
	$(DC) ps

# Clean up volumes (Warning: This deletes your database data!)
clean-data:
	$(DC) down -v

# Test the Java project
test:
	$(MVN) test

# Clean the Java project
clean:
	$(MVN) clean

# Full build of the Java project
clean-install:
	$(MVN) clean install

# Connect to redis-cli
redis:
	docker exec -it nexus-redis redis-cli

# Connect to pgsql
pg:
	docker exec -it nexus-db psql -U nexus_user -d nexus_db