.DEFAULT_GOAL := help
SHELL := /usr/bin/env bash

GRADLE := ./gradlew

.PHONY: help
help: ## Show this help
	@awk 'BEGIN {FS = ":.*##"; printf "\n\033[1mEventim Booking Engine\033[0m\n\n"} \
	  /^[a-zA-Z_-]+:.*?##/ { printf "  \033[36m%-16s\033[0m %s\n", $$1, $$2 } \
	  /^##@/ { printf "\n\033[1m%s\033[0m\n", substr($$0, 5) }' $(MAKEFILE_LIST)
	@echo ""

##@ Local development
.PHONY: dev-up
dev-up: ## Start local Postgres (both databases)
	docker compose up -d --wait

.PHONY: dev-down
dev-down: ## Stop local Postgres, keep data
	docker compose stop

.PHONY: dev-reset
dev-reset: ## Stop local Postgres and wipe its volume
	docker compose down -v

.PHONY: run-booking
run-booking: ## Run booking-service (auto-starts Postgres)
	$(GRADLE) :services:booking-service:bootRun

.PHONY: run-payment
run-payment: ## Run payment-service (auto-starts Postgres)
	$(GRADLE) :services:payment-service:bootRun

##@ Build and test
.PHONY: build
build: ## Compile and assemble both services
	$(GRADLE) build -x test

.PHONY: test
test: ## Run all tests
	$(GRADLE) test

.PHONY: check
check: ## Full verification (compile + tests)
	$(GRADLE) build

.PHONY: clean
clean: ## Remove build output
	$(GRADLE) clean

##@ Cluster
.PHONY: cluster-up
cluster-up: ## Registry + kind cluster + kapp-controller
	./scripts/cluster-up.sh

.PHONY: cluster-down
cluster-down: ## Delete cluster and registry
	./scripts/cluster-down.sh

.PHONY: cluster-recycle
cluster-recycle: ## Delete and recreate the cluster, keeping the registry
	./scripts/cluster-down.sh --keep-registry && ./scripts/cluster-up.sh

.PHONY: verify-platform
verify-platform: ## Prove push -> fetch -> ytt -> kbld -> kapp works
	./scripts/verify-platform.sh

.PHONY: setup
setup: ## Full deliverable path: cluster, build, publish, deploy
	./scripts/setup.sh

.PHONY: smoke
smoke: ## Smoke-test the deployed stack
	./scripts/smoke-test.sh

##@ Diagnostics
.PHONY: status
status: ## Show cluster, package and pod state
	@kubectl get packagerepositories,packageinstalls,pods -n $${APP_NAMESPACE:-eventim} 2>/dev/null \
	  || echo "cluster not reachable — run 'make cluster-up'"

.PHONY: registry-catalog
registry-catalog: ## List what has been pushed to the local registry
	@curl -fsS http://localhost:$${REGISTRY_PORT:-5001}/v2/_catalog | python3 -m json.tool \
	  || echo "registry not reachable — run 'make cluster-up'"
