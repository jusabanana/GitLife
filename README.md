<div align="center">
  
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="app icon" width="120" height="120"/>
  
  # GitLife
  
</div>

## Contents

- [About](#about)
- [Features](#features)
- [Building It Yourself](#building-it-yourself)

## About

GitLife is an Open-Source Android app store built on Kotlin so that you can find, install, and stay up-to-date with other Open-Source Android apps that are on GitHub.
The app store **does not use a hosted server**, and instead fetches apps directly using the GitHub API, hence **no user data is collected.**

The latest stable release is [v1.0.0](https://github.com/jusabanana/GitLife/releases/v1.0.0)

> [!NOTE]
> Since it the app does not use a pre-defined list of apps, there may be some search results that are not Android apps (these are shown with "No releases available"). Hope you understand :p

## Features

<sub>Mostly typical app store features lol</sub>

- Auto-updates for *apps downloaded through GitLife.*
- Filtering auto-updates for stable releases only.
- WiFi-only updates.
- Configure GitHub Personal Access Token (with all repositories' Metadata Read permission) for higher rate limits.
- Local app ratings (just coz)

## Building It Yourself

This guide is for Linux environments. If you are on a Windows environment, you may run the windows equivalents to the commands below and the contents of [the build file.](build.sh)

&nbsp;

Install all required packages:
```bash
apt update -y && \
apt upgrade -y && \
apt install -y git openjdk-17-jdk curl wget
```
<sub>The commands above are for Ubuntu/Debian. Replace these commands with your Distribution's package manager equivalents. All other commands are universal.</sub>

&nbsp;
&nbsp;

Install the Android SDK with API 35 (skip to the next step if you already have this installed):
```bash
mkdir -p android-sdk &&\
cd android-sdk && \
export ANDROID_HOME="$PWD" && \
export ANDROID_SDK_ROOT=$ANDROID_HOME && \
mkdir -p cmdline-tools && \
wget -O cmdline-tools.zip https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip && \
unzip cmdline-tools.zip && \
mv cmdline-tools cmdline-tools-temp && \
mv cmdline-tools-temp cmdline-tools/latest && \
rm cmdline-tools.zip && \
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/build-tools/36.0.0:$PATH" && \
yes | sdkmanager --licenses && \
sdkmanager "platform-tools" "platforms;android-35" "build-tools;36.0.0"
```

&nbsp;
  
Clone this repository:
```bash
git clone https://github.com/jusabanana/GitLife.git
```

&nbsp;
  
Move to the repository folder:
```bash
cd GitLife
```

&nbsp;
  
- [Debug Builds](#debug-builds)
- [Release Builds](#release-builds)

### Debug Builds

