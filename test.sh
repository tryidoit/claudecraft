#!/bin/sh
cd "$(dirname "$0")" && d=$(mktemp -d) && javac -d $d src/main/java/dev/claudecraft/Shapes.java src/main/java/dev/claudecraft/Syntax.java src/main/java/dev/claudecraft/Tools.java src/main/java/dev/claudecraft/LoopGuard.java test/*.java && java -cp $d dev.claudecraft.EditTest && java -cp $d dev.claudecraft.LoopGuardTest && java -cp $d dev.claudecraft.Benchmark
