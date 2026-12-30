#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
src=app/src/main/java/id/min4/bellphysicalpilot
files=("$src"/{Lease,UnifiedGate,AlarmController,SpecialEnvelope,PlaybackArbiter,AudioHub,DryRunAudioProbe,PlaybackLifecycle,TtsVoicePolicy,PhysicalTestPolicy}.java tools/{UnifiedJvmCheck,PlaybackArbiterTest,IntegratedAudioJvmCheck,PlaybackLifecycleTest,TtsVoicePolicyTest,PhysicalPolicyTest}.java)
if command -v javac >/dev/null; then javac -source 17 -target 17 -d "$tmp" "${files[@]}"
else java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$tmp" "${files[@]}"; fi
java -cp "$tmp" id.min4.bellphysicalpilot.UnifiedJvmCheck
java -cp "$tmp" id.min4.bellphysicalpilot.PlaybackArbiterTest
java -cp "$tmp" id.min4.bellphysicalpilot.IntegratedAudioJvmCheck
java -cp "$tmp" id.min4.bellphysicalpilot.PlaybackLifecycleTest
java -Djava.locale.useOldISOCodes=false -cp "$tmp" id.min4.bellphysicalpilot.TtsVoicePolicyTest
java -Djava.locale.useOldISOCodes=true -cp "$tmp" id.min4.bellphysicalpilot.TtsVoicePolicyTest

java -cp "$tmp" id.min4.bellphysicalpilot.PhysicalPolicyTest
