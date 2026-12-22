#!/usr/bin/env bash
# Debug builds only: send the agent on the attached phone a prompt (and optionally pick the model).
#   scripts/ask.sh "Build me a tea timer"                      # current model and conversation
#   KILN_LOCAL=qwen3:4b scripts/ask.sh --new "How's my battery?" # Ollama on this Mac over adb reverse
set -euo pipefail
NEW=false; [[ "${1:-}" == "--new" ]] && { NEW=true; shift; }
args=(-n com.hejitech.kiln/.ui.MainActivity --es prompt64 "$(printf '%s' "$1" | base64 | tr -d '\n')")
if [[ -n "${KILN_LOCAL:-}" ]]; then
  adb reverse tcp:11434 tcp:11434 >/dev/null
  args+=(--es provider kiln-local --es localModel "$KILN_LOCAL" --ez newConversation "$NEW")
elif [[ "$NEW" == true ]]; then
  args+=(--es provider deepseek-official --ez newConversation true)
fi
adb shell am start "${args[@]}" >/dev/null
