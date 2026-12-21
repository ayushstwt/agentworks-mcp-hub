#!/bin/sh
# Checks that compose.full.yaml is valid and names every required variable that is missing.
# Uses dummy values only and starts nothing.
set -eu
cd "$(dirname "$0")/../.."

required="MCPHUB_ADMIN_API_KEY MCPHUB_SECRET_KEY GROQ_API_KEY GROQ_MODEL POSTGRES_PASSWORD"

# An empty file instead of .env, so that local values cannot hide a problem.
env_file=$(mktemp)
output=$(mktemp)
trap 'rm -f "$env_file" "$output"' EXIT

config() {
	docker compose --env-file "$env_file" -f compose.full.yaml --profile demo config --quiet
}

for name in $required; do
	export "$name=dummy"
done
config
echo "valid with all variables"

for name in $required; do
	unset "$name"
	if config 2>"$output"; then
		echo "accepted without $name" >&2
		exit 1
	fi
	if ! grep -q "$name" "$output"; then
		echo "the error for a missing $name does not name it" >&2
		exit 1
	fi
	echo "refused without $name"
	export "$name=dummy"
done
