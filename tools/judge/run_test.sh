#!/bin/sh
# 使い方: tools/judge/run_test.sh   （javac 単体。MC なしで動く部分だけ）
set -e
R=$(cd "$(dirname "$0")/../.." && pwd)
O=${TMPDIR:-/tmp}/judge_test
rm -rf "$O"; mkdir -p "$O/classes"
J=$R/src/judge/main/java/dev/pixelforge/judge
javac -encoding UTF-8 -d "$O/classes" "$R"/src/core/java/dev/pixelforge/core/*.java \
  "$J/JsonLite.java" "$J/Scoring.java" "$J/PngEncoder.java" "$J/JudgeConfig.java" "$J/PetJudge.java" "$J/ShieldBreak.java" "$J/Boost.java" "$J/ScoreText.java" "$J/ConvertRule.java" "$J/AuthorLine.java" "$J/ClaudeClient.java" "$R/tools/judge/JudgeTest.java"
java -Dfile.encoding=UTF-8 -Dhttp.nonProxyHosts='*' -cp "$O/classes" JudgeTest "$O/out" "$J"
python3 "$R/tools/judge/check_png.py" "$O/out"
