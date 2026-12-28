#!/usr/bin/env bash
set -euo pipefail
project_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$project_root"
if [[ -n "${JAVA_HOME:-}" ]]; then
    java_bin="$JAVA_HOME/bin/java"
    if [[ ! -x "$java_bin" ]]; then
        echo "JDK 17 is required. JAVA_HOME does not contain bin/java: $JAVA_HOME" >&2
        exit 1
    fi
    export PATH="$JAVA_HOME/bin:$PATH"
else
    java_bin="java"
fi
java_info="$("$java_bin" -version 2>&1)" || {
    echo 'JDK 17 is required. Configure JAVA_HOME.' >&2
    exit 1
}
if [[ ! "$java_info" =~ version\ \"17[.\"] ]]; then
    echo 'JDK 17 is required. Configure JAVA_HOME.' >&2
    exit 1
fi
# Calling through bash also works when the checkout lacks the executable bit.
bash ./gradlew :app:testDebugUnitTest :app:lintBeta :app:assembleBeta --console=plain --no-configuration-cache
