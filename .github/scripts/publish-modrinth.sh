#!/usr/bin/env bash
set -euo pipefail

API="${MODRINTH_API:-https://api.modrinth.com}"
TAG="${GITHUB_REF_NAME:?GITHUB_REF_NAME is not set}"
VERSION="${TAG#v}"

: "${MODRINTH_TOKEN:?Add the MODRINTH_TOKEN repository secret}"
: "${MODRINTH_PROJECT:?Add the MODRINTH_PROJECT repository variable (project slug or ID)}"
: "${GAME_VERSIONS:?Add the MODRINTH_GAME_VERSIONS repository variable (comma-separated, e.g. 1.21.9,1.21.10)}"
LOADERS="${LOADERS:-paper,spigot,bukkit,folia}"

JAR=$(ls target/OnlyFlags-*.jar 2>/dev/null | head -1 || true)
if [ -z "$JAR" ] || [ ! -s notes.md ]; then
  echo "Missing target/OnlyFlags-*.jar or notes.md"
  exit 1
fi

case "$VERSION" in
  *alpha*) TYPE=alpha ;;
  *-*) TYPE=beta ;;
  *) TYPE=release ;;
esac

UA="VoidOLK/OnlyFlags/$VERSION (github.com/VoidOLK/OnlyFlags)"

KNOWN=$(curl -fsS -A "$UA" "$API/v2/tag/game_version" | jq -r '.[].version') || KNOWN=""
if [ -n "$KNOWN" ]; then
  VALID=()
  for v in $(tr ',' ' ' <<< "$GAME_VERSIONS"); do
    if grep -qxF -- "$v" <<< "$KNOWN"; then
      VALID+=("$v")
    else
      echo "Skipping game version '$v': Modrinth does not know it"
    fi
  done
  if [ ${#VALID[@]} -eq 0 ]; then
    echo "None of the configured game versions exist on Modrinth"
    exit 1
  fi
  GAME_VERSIONS=$(IFS=,; echo "${VALID[*]}")
fi

PROJECT_JSON=$(curl -fsS -A "$UA" "$API/v2/project/$MODRINTH_PROJECT") || {
  echo "Could not find the Modrinth project '$MODRINTH_PROJECT'. Check the MODRINTH_PROJECT variable."
  exit 1
}
PROJECT_ID=$(jq -er .id <<< "$PROJECT_JSON")

jq -n \
  --arg name "OnlyFlags $VERSION" \
  --arg number "$VERSION" \
  --arg type "$TYPE" \
  --arg project "$PROJECT_ID" \
  --arg gv "$GAME_VERSIONS" \
  --arg ld "$LOADERS" \
  --rawfile changelog notes.md \
  '{
    name: $name,
    version_number: $number,
    changelog: $changelog,
    dependencies: [],
    game_versions: ($gv | split(",") | map(gsub("^\\s+|\\s+$"; "")) | map(select(length > 0))),
    version_type: $type,
    loaders: ($ld | split(",") | map(gsub("^\\s+|\\s+$"; "")) | map(select(length > 0))),
    featured: false,
    project_id: $project,
    file_parts: ["file"],
    primary_file: "file"
  }' > modrinth-data.json

if ! curl --fail-with-body -sS -A "$UA" \
  -H "Authorization: $MODRINTH_TOKEN" \
  -F "data=<modrinth-data.json;type=application/json" \
  -F "file=@$JAR;type=application/java-archive" \
  "$API/v2/version" > modrinth-response.json; then
  echo "Modrinth rejected the upload:"
  cat modrinth-response.json
  echo
  exit 1
fi

echo "Published $(jq -r '.name + " (" + .id + ")"' modrinth-response.json) as $TYPE on Modrinth"
