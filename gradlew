#!/bin/sh

#
# Gradle start up script for UN*X
#

DIRNAME=$(dirname "$0")
APP_HOME=$DIRNAME

# Use the JDK from Android Studio if JAVA_HOME is not set
if [ -z "$JAVA_HOME" ] ; then
  if [ -x "/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/java" ] ; then
    JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
  fi
fi

if [ -n "$JAVA_HOME" ] ; then
  JAVACMD="$JAVA_HOME/bin/java"
else
  JAVACMD="java"
fi

CLASSPATH=$APP_HOME/gradle/wrapper/gradle-wrapper.jar

exec "$JAVACMD" \
  -classpath "$CLASSPATH" \
  org.gradle.wrapper.GradleWrapperMain \
  "$@"
