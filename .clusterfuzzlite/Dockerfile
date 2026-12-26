# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0

# ClusterFuzzLite builds the fuzz targets in this image (see build.sh). The image's own Java is 17,
# older than Praecepta's Java 21, so the targets get their own JDK and the Jazzer release the
# project's fuzz tests use (keep JAZZER_VERSION equal to jazzer.version in the root pom.xml), and the
# JSpecify annotations the engine compiles against (keep JSPECIFY_VERSION equal to jspecify.version).
# Every download is checked against its SHA-256.
FROM gcr.io/oss-fuzz-base/base-builder-jvm@sha256:1f0f89dce69043651dd608d2e12032e20239f943ac0cc1fdb33d9866ea0d0189

ARG JDK_URL=https://github.com/adoptium/temurin25-binaries/releases/download/jdk-25.0.5.1%2B2/OpenJDK25U-jdk_x64_linux_hotspot_25.0.5.1_2.tar.gz
ARG JDK_SHA256=760f91b22c3efc9bd1b64ff950598231be82928cc807e30691a0e7a2995a62c0
ARG JAZZER_VERSION=0.30.0
ARG JAZZER_SHA256=8bdeac017bcd3d9473c9772fac62111c4df830188571def1d001a1b743a62b2f
ARG JAZZER_API_SHA256=d36a725cfedcb7f3590206866cc2836f84d12afccf7c98912f5c720e4d2208d7
ARG JSPECIFY_VERSION=1.0.1
ARG JSPECIFY_SHA256=070d75f261fe4c5b8202508366715f7f2d4660f88c8ef7e6d3575e48c9683b66

RUN curl -fsSL -o /tmp/jdk.tar.gz "$JDK_URL" \
    && echo "$JDK_SHA256  /tmp/jdk.tar.gz" | sha256sum -c - \
    && mkdir "$SRC/jdk" \
    && tar -xzf /tmp/jdk.tar.gz -C "$SRC/jdk" --strip-components=1 \
    && rm /tmp/jdk.tar.gz \
    && curl -fsSL -o "$SRC/jazzer.jar" \
        "https://repo1.maven.org/maven2/com/code-intelligence/jazzer/$JAZZER_VERSION/jazzer-$JAZZER_VERSION.jar" \
    && echo "$JAZZER_SHA256  $SRC/jazzer.jar" | sha256sum -c - \
    && curl -fsSL -o "$SRC/jazzer-api.jar" \
        "https://repo1.maven.org/maven2/com/code-intelligence/jazzer-api/$JAZZER_VERSION/jazzer-api-$JAZZER_VERSION.jar" \
    && echo "$JAZZER_API_SHA256  $SRC/jazzer-api.jar" | sha256sum -c - \
    && curl -fsSL -o "$SRC/jspecify.jar" \
        "https://repo1.maven.org/maven2/org/jspecify/jspecify/$JSPECIFY_VERSION/jspecify-$JSPECIFY_VERSION.jar" \
    && echo "$JSPECIFY_SHA256  $SRC/jspecify.jar" | sha256sum -c -

COPY . $SRC/praecepta
WORKDIR $SRC/praecepta
COPY .clusterfuzzlite/build.sh $SRC/
