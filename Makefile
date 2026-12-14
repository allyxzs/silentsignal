# SilentSignal — atalhos de desenvolvimento (requer JDK 17+ e Maven no PATH)
MVN ?= mvn
JAR := core/target/silentsignal-core-2.0.0.jar

.PHONY: verify test package demo clean

verify: test demo

test:
	$(MVN) -B test

package:
	$(MVN) -B -DskipTests package

demo: package
	java -jar $(JAR) demo

clean:
	$(MVN) -B clean
