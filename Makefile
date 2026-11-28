# Everyday commands. `make` alone lists them.
.DEFAULT_GOAL := help
SHELL := /bin/bash

MVN := ./mvnw -B
COMPOSE := docker compose
# down and reset include the profile, so they also stop Prometheus, Grafana and Jaeger
COMPOSE_ALL := $(COMPOSE) --profile observability
INFRA := postgres redis kafka

.PHONY: help env keys build verify infra up observe down reset logs ps smoke sim

help: ## List the targets
	@grep -E '^[a-z-]+:.*## ' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*## "}; {printf "  make %-8s %s\n", $$1, $$2}'

env: ## Create .env with random secrets (only if it doesn't exist)
	@./scripts/gen-env.sh

keys: ## Create the token signing key pair in deploy/secrets (only if it doesn't exist)
	@./scripts/gen-keys.sh

build: ## Build every jar on the host, skipping tests
	$(MVN) -q -DskipTests package

verify: ## Compile and run all unit and integration tests
	$(MVN) verify

infra: env ## Start only Postgres, Redis and Kafka, and wait until they are healthy
	$(COMPOSE) up -d --wait $(INFRA)

up: env keys build ## Build the jars, then start the whole stack and wait until it is healthy
	$(COMPOSE) up -d --build --wait

observe: env keys build ## Like up, plus Prometheus (9090), Grafana (3000) and Jaeger (16686), with traces sent to Jaeger
	TRACING_EXPORT=true $(COMPOSE_ALL) up -d --build --wait

down: ## Stop the stack, keeping its data
	$(COMPOSE_ALL) down

reset: ## Stop the stack and delete all of its data
	$(COMPOSE_ALL) down -v

logs: ## Follow logs, for one service with s=<name> (for example make logs s=kafka)
	$(COMPOSE) logs -f $(s)

ps: ## Show the containers and their health
	$(COMPOSE) ps

smoke: ## Run the end-to-end happy path against the running stack (start it with make up)
	@./scripts/smoke.sh

# The simulator's heap is capped: it needs little, and the stack already uses most of a laptop's memory
sim: ## Run the load simulator against the running stack, for example make sim ARGS="--drivers=50 --riders=20 --duration=5m"
	$(MVN) -q -DskipTests -pl tools/simulator package
	java -Xmx256m -jar tools/simulator/target/ridegrid-simulator-*.jar $(ARGS)
