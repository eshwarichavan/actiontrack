@echo off
rem ActionTrack launcher (T-02). Build first: mvn -o package
java -jar "%~dp0target\actiontrack.jar" %*
