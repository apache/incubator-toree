#
# Licensed to the Apache Software Foundation (ASF) under one or more
# contributor license agreements.	See the NOTICE file distributed with
# this work for additional information regarding copyright ownership.
# The ASF licenses this file to You under the Apache License, Version 2.0
# (the "License"); you may not use this file except in compliance with
# the License.	You may obtain a copy of the License at
#
#		 http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License
#

.PHONY: help clean clean-dist .clean-binder-image .clean-toree-dev-image \
     build dev test system-test test-travis release pip-release bin-release \
     dev-binder \
     audit audit-licenses

BASE_VERSION?=0.6.0.dev0
VERSION=$(BASE_VERSION)-incubating
COMMIT=$(shell git rev-parse --short=12 --verify HEAD)
ifeq (, $(findstring dev, $(VERSION)))
IS_SNAPSHOT?=false
else
IS_SNAPSHOT?=true
SNAPSHOT:=-SNAPSHOT
endif

APACHE_SPARK_VERSION?=3.5.10
# An empty APACHE_SPARK_VERSION, as a wrapper script may export, counts as unset,
# as it does in build.sbt and etc/tools/release-build.sh.
ifeq ($(strip $(APACHE_SPARK_VERSION)),)
override APACHE_SPARK_VERSION:=3.5.10
endif
# Scala binary version. Spark 3.5 ships 2.12 (default) and 2.13; Spark 4 ships
# 2.13 only. The exact Scala release follows from the Spark version in build.sbt.
# An empty SCALA_VERSION, as a wrapper script may export, counts as unset.
ifeq ($(strip $(SCALA_VERSION)),)
ifeq ($(firstword $(subst ., ,$(APACHE_SPARK_VERSION))),3)
override SCALA_VERSION:=2.12
else
override SCALA_VERSION:=2.13
endif
endif
# JDK version installed in the system-test image
JAVA_VERSION?=17
IMAGE?=jupyter/all-spark-notebook:latest
EXAMPLE_IMAGE?=apache/toree-examples
TOREE_DEV_IMAGE?=apache/toree-dev
# One image and stamp per Spark/Scala/Java combination, so changing a version
# builds the matching image instead of reusing the last one built.
TOREE_DEV_CONFIG:=spark$(APACHE_SPARK_VERSION)-scala$(SCALA_VERSION)-java$(JAVA_VERSION)
TOREE_DEV_IMAGE_TAG:=$(TOREE_DEV_IMAGE):$(TOREE_DEV_CONFIG)
# Java 9+ binds a bare debugger port to the container's loopback, where the
# published port cannot reach it. Java 8 rejects the `*:` form.
JDWP_ADDRESS:=$(if $(filter 8,$(JAVA_VERSION)),5005,*:5005)
TOREE_DEV_IMAGE_STAMP:=.toree-dev-image-$(TOREE_DEV_CONFIG)
GPG?=gpg
MAVEN_GPG_PASSPHRASE?=
BINDER_IMAGE?=apache/toree-binder
DOCKER_WORKDIR?=/srv/toree
DOCKER_ARGS?=
define DOCKER
docker run -t --rm \
	--workdir $(DOCKER_WORKDIR) \
	-e PYTHONPATH='/srv/toree' \
	-v `pwd`:/srv/toree $(DOCKER_ARGS)
endef

RUN=$(RUN_PREFIX)$(1)$(RUN_SUFFIX)

ENV_OPTS:=APACHE_SPARK_VERSION=$(APACHE_SPARK_VERSION) SCALA_VERSION=$(SCALA_VERSION) VERSION=$(VERSION) IS_SNAPSHOT=$(IS_SNAPSHOT)

ASSEMBLY_JAR:=toree-assembly_$(SCALA_VERSION)-$(VERSION)$(SNAPSHOT).jar
ASSEMBLY_POM:=toree-assembly_$(SCALA_VERSION)-$(VERSION)$(SNAPSHOT).pom

# Make compares timestamps, not variables, so record the configuration the jars
# are built for in a file that changes only when it does. Switching the Spark or
# Scala version then rebuilds the jars and packages built for another one. (The
# system-test image has one stamp per Spark/Scala/Java combination instead.) The
# rule always runs, so the file comes back after clean, but it rewrites the file
# only when its content changes.
BUILD_CONFIG:=target/build-config
BUILD_CONFIG_VALUE:=spark=$(APACHE_SPARK_VERSION) scala=$(SCALA_VERSION) version=$(VERSION)$(SNAPSHOT)

.PHONY: FORCE
$(BUILD_CONFIG): FORCE
	@mkdir -p $(dir $@)
	@echo '$(BUILD_CONFIG_VALUE)' | cmp -s - $@ 2>/dev/null || echo '$(BUILD_CONFIG_VALUE)' > $@

.DEFAULT_GOAL := help

help:
	@echo '	'
	@echo '	audit - run audit tools against the source code'
	@echo '	clean - clean build files'
	@echo '	dist - build a directory with contents to package'
	@echo '	build - builds assembly'
	@echo '	test - run all units'
	@echo '	system-test - run all system tests'
	@echo '	release - creates packaged distribution'
	@echo '	dev-binder - starts a docker image with Jupyter Notebook and Toree for using with Binder'
	@echo '	jupyter - starts a docker image with Jupyter Notebook with Toree installed'
	@echo '	'
	@echo '	Variables: APACHE_SPARK_VERSION (default 3.5.10), SCALA_VERSION (2.12 for'
	@echo '	Spark 3.5, 2.13 for Spark 4), JAVA_VERSION (system-test image, default 17)'
	@echo '	'

build-info:
	@echo '$(ENV_OPTS) $(VERSION)'

clean-dist:
	-rm -rf dist

clean: VM_WORKDIR=/src/toree-kernel
clean: clean-dist
	$(call RUN,$(ENV_OPTS) sbt clean)
	-find . -name target -type d -exec rm -fr {} +
	-find . -name .ipynb_checkpoints  -type d -exec rm -fr {} +

.clean-toree-dev-image:
	@rm -f $(TOREE_DEV_IMAGE_STAMP)
	@-docker rmi -f $(TOREE_DEV_IMAGE_TAG)

# The image copies dist/toree and etc/kernel.json, so it depends on them too.
$(TOREE_DEV_IMAGE_STAMP): Dockerfile.toree-dev etc/kernel.json dist/toree dist/toree/lib dist/toree/bin ${shell find ./etc/bin/*}
	@docker build -t $(TOREE_DEV_IMAGE_TAG) -f Dockerfile.toree-dev \
		--build-arg APACHE_SPARK_VERSION=$(APACHE_SPARK_VERSION) \
		--build-arg SCALA_VERSION=$(SCALA_VERSION) \
		--build-arg JAVA_VERSION=$(JAVA_VERSION) \
		.
	touch $@

.clean-binder-image:
	@rm -f .binder-image
	@-docker rmi -f $(BINDER_IMAGE)

.binder-image: .clean-binder-image
	@docker build --rm -t $(BINDER_IMAGE) .
	touch $@

dev-binder: .binder-image
	@docker run --rm -t -p 8888:8888	\
		-v `pwd`:/home/main/notebooks \
		--workdir /home/main/notebooks $(BINDER_IMAGE) \
		/home/main/start-notebook.sh --ip=0.0.0.0

SPARK_MONITOR_JAR:=toree-spark-monitor-plugin-assembly_$(SCALA_VERSION)-$(VERSION)$(SNAPSHOT).jar

target/scala-$(SCALA_VERSION)/$(ASSEMBLY_JAR): VM_WORKDIR=/src/toree-kernel
target/scala-$(SCALA_VERSION)/$(ASSEMBLY_JAR): ${shell find ./*/src/main/**/*}
target/scala-$(SCALA_VERSION)/$(ASSEMBLY_JAR): ${shell find ./*/build.sbt}
target/scala-$(SCALA_VERSION)/$(ASSEMBLY_JAR): ${shell find ./project/*.scala} ${shell find ./project/*.sbt}
target/scala-$(SCALA_VERSION)/$(ASSEMBLY_JAR): dist/toree-legal project/build.properties build.sbt $(BUILD_CONFIG)
	$(call RUN,$(ENV_OPTS) sbt root/assembly)
	@# sbt-assembly keeps a jar it considers up to date with its old timestamp;
	@# touch it so the copies in dist/ follow a switch back to an earlier build.
	@# Check first that sbt wrote the jar under the name make expects, so the
	@# touch never creates an empty one.
	@test -s $@ || { echo "sbt did not produce $@" >&2; exit 1; }
	@touch $@

spark-monitor-plugin/target/scala-$(SCALA_VERSION)/$(SPARK_MONITOR_JAR): VM_WORKDIR=/src/toree-kernel
spark-monitor-plugin/target/scala-$(SCALA_VERSION)/$(SPARK_MONITOR_JAR): ${shell find ./spark-monitor-plugin/src/main/**/*}
spark-monitor-plugin/target/scala-$(SCALA_VERSION)/$(SPARK_MONITOR_JAR): spark-monitor-plugin/build.sbt
spark-monitor-plugin/target/scala-$(SCALA_VERSION)/$(SPARK_MONITOR_JAR): ${shell find ./project/*.scala} ${shell find ./project/*.sbt}
spark-monitor-plugin/target/scala-$(SCALA_VERSION)/$(SPARK_MONITOR_JAR): dist/toree-legal project/build.properties build.sbt $(BUILD_CONFIG)
	$(call RUN,$(ENV_OPTS) sbt sparkMonitorPlugin/assembly)
	@test -s $@ || { echo "sbt did not produce $@" >&2; exit 1; }
	@touch $@

build: target/scala-$(SCALA_VERSION)/$(ASSEMBLY_JAR) spark-monitor-plugin/target/scala-$(SCALA_VERSION)/$(SPARK_MONITOR_JAR)

test: VM_WORKDIR=/src/toree-kernel
test:
	$(call RUN,$(ENV_OPTS) JAVA_OPTS="-Xmx4096M" sbt compile test)

sbt-%: $(BUILD_CONFIG)
	$(call RUN,$(ENV_OPTS) sbt $(subst sbt-,,$@) )

dist/toree/lib: target/scala-$(SCALA_VERSION)/$(ASSEMBLY_JAR) spark-monitor-plugin/target/scala-$(SCALA_VERSION)/$(SPARK_MONITOR_JAR)
	@mkdir -p dist/toree/lib
	@# etc/bin/run.sh starts the one toree-assembly_*.jar it finds; drop jars from other builds
	@rm -f dist/toree/lib/toree-*.jar
	@cp target/scala-$(SCALA_VERSION)/$(ASSEMBLY_JAR) dist/toree/lib/.
	@cp spark-monitor-plugin/target/scala-$(SCALA_VERSION)/$(SPARK_MONITOR_JAR) dist/toree/lib/.

dist/toree/bin: ${shell find ./etc/bin/*}
	@mkdir -p dist/toree/bin
	@cp -r etc/bin/* dist/toree/bin/.

dist/toree/VERSION:
	@mkdir -p dist/toree
	@echo "VERSION: $(VERSION)" > dist/toree/VERSION
	@echo "COMMIT: $(COMMIT)" >> dist/toree/VERSION

dist/toree/logo-64x64.png:
	@mkdir -p dist/toree
	@cp -r etc/logo-64x64.png dist/toree/logo-64x64.png

dist/toree-legal/LICENSE: LICENSE etc/legal/LICENSE_extras
	@mkdir -p dist/toree-legal
	@cat LICENSE > dist/toree-legal/LICENSE
	@echo '\n' >> dist/toree-legal/LICENSE
	@cat etc/legal/LICENSE_extras >> dist/toree-legal/LICENSE

dist/toree-legal/NOTICE: NOTICE etc/legal/NOTICE_extras
	@mkdir -p dist/toree-legal
	@cat NOTICE > dist/toree-legal/NOTICE
	@echo '\n' >> dist/toree-legal/NOTICE
	@cat etc/legal/NOTICE_extras >> dist/toree-legal/NOTICE

dist/toree-legal/DISCLAIMER:
	@mkdir -p dist/toree-legal
	@cp DISCLAIMER dist/toree-legal/DISCLAIMER

dist/toree-legal: dist/toree-legal/LICENSE dist/toree-legal/NOTICE dist/toree-legal/DISCLAIMER
	@cp -R etc/legal/licenses dist/toree-legal/.

# The deployed POM is generated rather than hand-maintained so that the version
# and the incubation disclaimer have a single source of truth. awk reads the
# disclaimer as data, so no character in DISCLAIMER can break the substitution
# the way it could in a sed replacement.
dist/toree/$(ASSEMBLY_POM): etc/templates/toree-assembly-pom.xml DISCLAIMER
	@mkdir -p dist/toree
	@# drop the POM of a build for another Scala version
	@rm -f dist/toree/toree-assembly_*.pom
	@awk -v version='$(VERSION)$(SNAPSHOT)' -v scala_binary_version='$(SCALA_VERSION)' ' \
		$$0 == "@DISCLAIMER@" { \
			while ((getline line < "DISCLAIMER") > 0) { \
				if (line == "") print ""; else print "    " line \
			} \
			close("DISCLAIMER"); \
			next \
		} \
		{ gsub(/@VERSION@/, version); gsub(/@SCALA_BINARY_VERSION@/, scala_binary_version); print } \
	' etc/templates/toree-assembly-pom.xml > dist/toree/$(ASSEMBLY_POM)

dist/toree: dist/toree/VERSION dist/toree/logo-64x64.png dist/toree-legal dist/toree/lib dist/toree/bin dist/toree/$(ASSEMBLY_POM) RELEASE_NOTES.md
	@cp -R dist/toree-legal/* dist/toree
	@cp RELEASE_NOTES.md dist/toree/RELEASE_NOTES.md

dist: dist/toree pip-release

dev: DOCKER_WORKDIR=/srv/toree/etc/examples/notebooks
dev: SUSPEND=n
dev: DEBUG_PORT=5005
dev: dist $(TOREE_DEV_IMAGE_STAMP)
	@$(DOCKER) \
		-e SPARK_OPTS="--master=local[4] --driver-java-options=-agentlib:jdwp=transport=dt_socket,server=y,suspend=$(SUSPEND),address=$(JDWP_ADDRESS)" \
		-p $(DEBUG_PORT):5005 -p 8888:8888 $(TOREE_DEV_IMAGE_TAG) \
		bash -c "jupyter lab --debug --ip=* --no-browser"

define JUPYTER_COMMAND
pip install toree-$(VERSION).tar.gz
jupyter toree install --interpreters=Scala,SQL
cd /srv/toree/etc/examples/notebooks
jupyter lab --debug --ip=* --no-browser
endef

export JUPYTER_COMMAND
jupyter: DOCKER_WORKDIR=/srv/toree/dist/toree-pip
jupyter: SUSPEND=n
jupyter: DEBUG_PORT=5005
jupyter: $(TOREE_DEV_IMAGE_STAMP) pip-release
	@$(DOCKER) \
		-e SPARK_OPTS="--master=local[4] --driver-java-options=-agentlib:jdwp=transport=dt_socket,server=y,suspend=$(SUSPEND),address=$(JDWP_ADDRESS)" \
		-p $(DEBUG_PORT):5005 -p 8888:8888 $(TOREE_DEV_IMAGE_TAG) \
		bash -c "$$JUPYTER_COMMAND"

################################################################################
# System Tests Using Jupyter Kernel Test (https://github.com/jupyter/jupyter_kernel_test)
################################################################################
SYSTEM_TEST_RESOURCES:=target/system-test-resources
SYSTEM_TEST_ADDJAR_SRC:=etc/system-test/addjar/org/apache/toree/systemtest/TestClass.java

# Build the %AddJar test fixture from source instead of checking in a jar
# (ASF source releases cannot ship binaries). Target Java 8 so it loads on all supported JDKs.
$(SYSTEM_TEST_RESOURCES)/TestJar.jar: $(SYSTEM_TEST_ADDJAR_SRC)
	@rm -rf $(SYSTEM_TEST_RESOURCES)/classes
	@mkdir -p $(SYSTEM_TEST_RESOURCES)/classes
	javac -source 8 -target 8 -Xlint:-options -d $(SYSTEM_TEST_RESOURCES)/classes $<
	jar cf $@ -C $(SYSTEM_TEST_RESOURCES)/classes .

# Run against a standalone Spark master/worker instead of local mode so executors
# live in separate JVMs; local mode shares one JVM and never exercises shipping
# cell-defined classes to executors.
system-test: pip-release $(TOREE_DEV_IMAGE_STAMP) $(SYSTEM_TEST_RESOURCES)/TestJar.jar
	@echo '-- Running jupyter kernel tests'
	@docker run -t --rm \
		-v `pwd`/dist/toree-pip:/srv/toree-pip \
		-v `pwd`/test_toree.py:/srv/test_toree.py \
		-v `pwd`/$(SYSTEM_TEST_RESOURCES):/srv/system-test-resources \
		-e EXPECTED_JAVA_VERSION=$(JAVA_VERSION) \
		-e EXPECTED_SPARK_VERSION=$(APACHE_SPARK_VERSION) \
		-e EXPECTED_SCALA_VERSION=$(SCALA_VERSION) \
		--user=root \
		$(TOREE_DEV_IMAGE_TAG) \
		bash -c "(cd /srv/system-test-resources && python -m http.server 8000 &) && \
		/usr/local/spark/sbin/start-master.sh --host localhost --port 7077 && \
		SPARK_WORKER_CORES=2 SPARK_WORKER_MEMORY=1g /usr/local/spark/sbin/start-worker.sh spark://localhost:7077 && \
		export SPARK_OPTS=\"\$$SPARK_OPTS --master spark://localhost:7077 --total-executor-cores 2 --executor-memory 512m\" && \
		rm -rf /usr/local/share/jupyter/kernels/apache_toree_scala/ && \
		rm -rf /usr/local/share/jupyter/kernels/toree/ && \
		pip install /srv/toree-pip/toree*.tar.gz && jupyter toree install --interpreters=Scala && \
		pip install jupyter_kernel_test==0.7.0 && python /srv/test_toree.py"

################################################################################
# Jars
################################################################################
publish-jars:
	@$(ENV_OPTS) MAVEN_GPG_PASSPHRASE='$(MAVEN_GPG_PASSPHRASE)' GPG=$(GPG) sbt publish-signed

################################################################################
# PIP PACKAGE
################################################################################
dist/toree-pip/toree-$(VERSION).tar.gz: DOCKER_WORKDIR=/srv/toree/dist/toree-pip
dist/toree-pip/toree-$(VERSION).tar.gz: dist/toree dist/toree/lib
	@mkdir -p dist/toree-pip
	@rm -rf dist/toree-pip/toree
	@cp -r dist/toree dist/toree-pip
	@rm -f dist/toree-pip/toree/$(ASSEMBLY_POM)
	@cp dist/toree/LICENSE dist/toree-pip/LICENSE
	@cp dist/toree/NOTICE dist/toree-pip/NOTICE
	@cp dist/toree/DISCLAIMER dist/toree-pip/DISCLAIMER
	@cp dist/toree/VERSION dist/toree-pip/VERSION
	@cp dist/toree/RELEASE_NOTES.md dist/toree-pip/RELEASE_NOTES.md
	@rm -rf dist/toree-pip/licenses
	@cp -R dist/toree/licenses dist/toree-pip/licenses
	@cp -rf etc/pip_install/* dist/toree-pip/.
	printf "__version__ = '$(BASE_VERSION)'\n" >> dist/toree-pip/toree/_version.py
	printf "__commit__ = '$(COMMIT)'\n" >> dist/toree-pip/toree/_version.py
	@$(DOCKER) --user=root $(IMAGE) python setup.py sdist --dist-dir=.
	@mv dist/toree-pip/toree-$(BASE_VERSION).tar.gz dist/toree-pip/toree-$(VERSION).tar.gz

	@$(DOCKER) -p 8888:8888 --user=root	$(IMAGE) bash -c 'pip install toree-$(VERSION).tar.gz && jupyter toree install'

dist/apache-toree-pip/apache-toree-$(VERSION).tar.gz: DOCKER_WORKDIR=/srv/toree/dist/apache-toree-pip
dist/apache-toree-pip/apache-toree-$(VERSION).tar.gz: dist/toree dist/toree/lib
	@mkdir -p dist/apache-toree-pip
	@rm -rf dist/apache-toree-pip/toree
	@cp -r dist/toree dist/apache-toree-pip
	@rm -f dist/apache-toree-pip/toree/$(ASSEMBLY_POM)
	@cp dist/toree/LICENSE dist/apache-toree-pip/LICENSE
	@cp dist/toree/NOTICE dist/apache-toree-pip/NOTICE
	@cp dist/toree/DISCLAIMER dist/apache-toree-pip/DISCLAIMER
	@cp dist/toree/VERSION dist/apache-toree-pip/VERSION
	@cp dist/toree/RELEASE_NOTES.md dist/apache-toree-pip/RELEASE_NOTES.md
	@rm -rf dist/apache-toree-pip/licenses
	@cp -R dist/toree/licenses dist/apache-toree-pip/licenses
	@cp -rf etc/pip_install/* dist/apache-toree-pip/.
	@printf "__version__ = '$(BASE_VERSION)'\n" >> dist/apache-toree-pip/toree/_version.py
	@printf "__commit__ = '$(COMMIT)'\n" >> dist/apache-toree-pip/toree/_version.py
	@sed -i -e "s#name='toree'#name='apache-toree'#g" dist/apache-toree-pip/setup.py
	@$(DOCKER) --user=root $(IMAGE) python setup.py sdist --dist-dir=.
	@mv dist/apache-toree-pip/apache-toree-$(BASE_VERSION).tar.gz dist/apache-toree-pip/apache-toree-$(VERSION).tar.gz

	@$(DOCKER) -p 8888:8888 --user=root	$(IMAGE) bash -c 'pip install apache-toree-$(VERSION).tar.gz && jupyter toree install'


pip-release: dist/toree-pip/toree-$(VERSION).tar.gz dist/apache-toree-pip/apache-toree-$(VERSION).tar.gz

dist/toree-pip/toree-$(VERSION).tar.gz.asc dist/toree-pip/toree-$(VERSION).tar.gz.sha512: dist/toree-pip/toree-$(VERSION).tar.gz
	@MAVEN_GPG_PASSPHRASE='$(MAVEN_GPG_PASSPHRASE)' GPG=$(GPG) etc/tools/./sign-file dist/toree-pip/toree-$(VERSION).tar.gz

dist/apache-toree-pip/apache-toree-$(VERSION).tar.gz.asc dist/apache-toree-pip/apache-toree-$(VERSION).tar.gz.sha512: dist/apache-toree-pip/apache-toree-$(VERSION).tar.gz
	@MAVEN_GPG_PASSPHRASE='$(MAVEN_GPG_PASSPHRASE)' GPG=$(GPG) etc/tools/./sign-file dist/apache-toree-pip/apache-toree-$(VERSION).tar.gz

sign-pip: dist/toree-pip/toree-$(VERSION).tar.gz.asc dist/toree-pip/toree-$(VERSION).tar.gz.sha512 dist/apache-toree-pip/apache-toree-$(VERSION).tar.gz.asc dist/apache-toree-pip/apache-toree-$(VERSION).tar.gz.sha512

publish-pip: PYPI_REPO?=https://pypi.python.org/pypi
publish-pip: PYPI_USER?=
publish-pip: PYPI_PASSWORD?=
publish-pip: PYPIRC=printf "[distutils]\nindex-servers =\n\tpypi\n\n[pypi]\nrepository: $(PYPI_REPO) \nusername: $(PYPI_USER)\npassword: $(PYPI_PASSWORD)" > ~/.pypirc;
publish-pip: sign-pip
	@docker run -t --rm \
		--workdir /srv/toree/dist/toree-pip \
		-e PYTHONPATH='/srv/toree' \
		-v `pwd`:/srv/toree $(DOCKER_ARGS) \
		$(IMAGE) bash -c '$(PYPIRC) pip install twine && \
		python setup.py register -r $(PYPI_REPO) && \
		twine upload -r pypi toree-$(VERSION).tar.gz toree-$(VERSION).tar.gz.asc'
	@docker run -t --rm \
		--workdir /srv/toree/dist/apache-toree-pip \
		-e PYTHONPATH='/srv/toree' \
		-v `pwd`:/srv/toree $(DOCKER_ARGS) \
		$(IMAGE) bash -c '$(PYPIRC) pip install twine && \
		python setup.py register -r $(PYPI_REPO) && \
		twine upload -r pypi apache-toree-$(VERSION).tar.gz apache-toree-$(VERSION).tar.gz.asc'

################################################################################
# BIN PACKAGE
################################################################################
dist/apache-toree-bin/apache-toree-$(VERSION)-bin.tar.gz: dist/toree dist/toree/lib
	@ln -s toree dist/apache-toree-$(VERSION)
	@mkdir -p dist/apache-toree-bin
	@(cd dist; tar -cvzhf apache-toree-bin/apache-toree-$(VERSION)-bin.tar.gz apache-toree-$(VERSION))
	@rm dist/apache-toree-$(VERSION)

bin-release: dist/apache-toree-bin/apache-toree-$(VERSION)-bin.tar.gz

dist/apache-toree-bin/apache-toree-$(VERSION)-bin.tar.gz.asc dist/apache-toree-bin/apache-toree-$(VERSION)-bin.tar.gz.sha512: dist/apache-toree-bin/apache-toree-$(VERSION)-bin.tar.gz
	@MAVEN_GPG_PASSPHRASE='$(MAVEN_GPG_PASSPHRASE)' GPG=$(GPG) etc/tools/./sign-file dist/apache-toree-bin/apache-toree-$(VERSION)-bin.tar.gz

sign-bin: dist/apache-toree-bin/apache-toree-$(VERSION)-bin.tar.gz.asc dist/apache-toree-bin/apache-toree-$(VERSION)-bin.tar.gz.sha512

publish-bin:

################################################################################
# SRC PACKAGE
################################################################################
dist/apache-toree-src/apache-toree-$(VERSION)-src.tar.gz:
	@mkdir -p dist/apache-toree-src
	@git archive HEAD --prefix apache-toree-$(VERSION)-src/ -o dist/apache-toree-src/apache-toree-$(VERSION)-src.tar.gz

src-release: dist/apache-toree-src/apache-toree-$(VERSION)-src.tar.gz

dist/apache-toree-src/apache-toree-$(VERSION)-src.tar.gz.asc dist/apache-toree-src/apache-toree-$(VERSION)-src.tar.gz.sha512: dist/apache-toree-src/apache-toree-$(VERSION)-src.tar.gz
	@MAVEN_GPG_PASSPHRASE='$(MAVEN_GPG_PASSPHRASE)' GPG=$(GPG) etc/tools/./sign-file dist/apache-toree-src/apache-toree-$(VERSION)-src.tar.gz

sign-src: dist/apache-toree-src/apache-toree-$(VERSION)-src.tar.gz.asc dist/apache-toree-src/apache-toree-$(VERSION)-src.tar.gz.sha512

publish-src:

################################################################################
# ALL PACKAGES
################################################################################
release: pip-release src-release bin-release sign

sign: sign-bin sign-src sign-pip

audit-licenses:
	@etc/tools/./check-licenses

audit: sign audit-licenses
	@etc/tools/./verify-release dist/apache-toree-bin dist/apache-toree-src dist/toree-pip dist/apache-toree-pip

publish: audit publish-bin publish-pip publish-src publish-jars

all: clean test system-test audit

all-travis: clean test system-test audit-licenses

clean-travis:
	find $(HOME)/.sbt -name "*.lock" | xargs rm
	find $(HOME)/.ivy2 -name "ivydata-*.properties" | xargs rm
