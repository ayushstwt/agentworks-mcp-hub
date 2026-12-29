#!/bin/sh
# Checks that the Dockerfiles build with the Maven version of the wrapper.
set -eu
cd "$(dirname "$0")/../.."

properties=.mvn/wrapper/maven-wrapper.properties
wrapper=$(sed -n 's|^distributionUrl=.*/apache-maven-\(.*\)-bin\.zip[[:space:]]*$|\1|p' "$properties")
if [ -z "$wrapper" ]; then
	echo "no Maven version found in $properties" >&2
	exit 1
fi

status=0
for file in Dockerfile demo/mcp-server/Dockerfile; do
	image=$(sed -n 's|^FROM maven:\(.*\)-eclipse-temurin-.*|\1|p' "$file")
	if [ "$image" = "$wrapper" ]; then
		echo "$file uses Maven $image"
	else
		echo "$file uses Maven '${image:-none found}', but the wrapper uses '$wrapper'" >&2
		status=1
	fi
done
exit "$status"
