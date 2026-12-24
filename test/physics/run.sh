#!/bin/sh
# 用法：sh test/physics/run.sh [1-12|bench]，环境变量 SCALAR=1 关掉 SIMD
cd "$(dirname "$0")/../.."
OUT=build/physics-check; mkdir -p $OUT
M="--add-modules jdk.incubator.vector"
javac -nowarn -encoding UTF-8 $M -d $OUT src/main/java/com/gaodynasty/gdynworld/internal/physics/solver/*.java test/physics/*.java || exit 1
java $M $JOPT ${SCALAR:+-Dlordera.physics.scalar=true} -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp $OUT ${MAIN:-SolverCheck} "$@"
