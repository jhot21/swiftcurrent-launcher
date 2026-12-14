# The environment the screenshot baselines are recorded and checked in. Roborazzi compares pixel
# for pixel and text rendering depends on the JDK and the fonts installed, so the gate and CI both
# run in this one image instead of on whatever machine happens to be at hand. It is linux/amd64
# only: Android's aapt2 ships only as an x86-64 Linux binary. See docs/CONTRIBUTING.md.
FROM eclipse-temurin:17.0.13_11-jdk@sha256:0613a19436dc8f745914b25235d43f3b0eddb8d432d19edce30ffaf2d2f95403

RUN apt-get update \
 && apt-get install -y --no-install-recommends unzip curl ca-certificates fontconfig \
 && rm -rf /var/lib/apt/lists/*

ENV ANDROID_HOME=/opt/android-sdk
ARG CMDLINE_TOOLS=commandlinetools-linux-11076708_latest.zip
ARG CMDLINE_TOOLS_SHA256=2d2d50857e4eb553af5a6dc3ad507a17adf43d115264b1afc116f95c92e5e258
RUN mkdir -p "$ANDROID_HOME/cmdline-tools" && cd /tmp \
 && curl -fsSLo cl.zip "https://dl.google.com/android/repository/$CMDLINE_TOOLS" \
 && echo "$CMDLINE_TOOLS_SHA256  cl.zip" | sha256sum -c - \
 && unzip -q cl.zip && mv cmdline-tools "$ANDROID_HOME/cmdline-tools/latest" && rm cl.zip
RUN yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --licenses >/dev/null \
 && "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "platforms;android-37.1" "build-tools;36.0.0"

WORKDIR /work
