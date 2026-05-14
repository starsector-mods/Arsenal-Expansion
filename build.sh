#!/bin/bash
set -e

# Ensure we're in the mod directory
cd "$(dirname "$0")"

STARSECTOR_CORE="../.."
MODS_DIR=".."

CLASSPATH=""
for jar in "$STARSECTOR_CORE"/*.jar; do
    if [ -f "$jar" ]; then
        if [ -z "$CLASSPATH" ]; then
            CLASSPATH="$jar"
        else
            CLASSPATH="$CLASSPATH:$jar"
        fi
    fi
done

# Helper function to add mod libraries via wildcard if they exist
add_to_classpath_glob() {
    for file in $1; do
        if [ -f "$file" ]; then
            CLASSPATH="$CLASSPATH:$file"
        fi
    done
}

add_to_classpath_glob "$MODS_DIR/LazyLib*/jars/LazyLib.jar"
add_to_classpath_glob "$MODS_DIR/MagicLib*/jars/MagicLib.jar"
add_to_classpath_glob "$MODS_DIR/*GraphicsLib*/jars/Graphics.jar"
add_to_classpath_glob "$MODS_DIR/Nexerelin*/jars/ExerelinCore.jar"
add_to_classpath_glob "$MODS_DIR/LunaLib*/jars/LunaLib.jar"

find jars/src -name "*.java" > sources.txt
mkdir -p bin
javac -Xlint:-options -Xlint:deprecation -Xlint:unchecked --release 17 -sourcepath "" -implicit:none -cp "$CLASSPATH" -d bin @sources.txt

cd bin
jar cf ../jars/raccoonarms.jar .
cd ..

echo "Jar built successfully"
