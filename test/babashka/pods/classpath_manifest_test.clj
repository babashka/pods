(ns babashka.pods.classpath-manifest-test
  (:require
   [babashka.pods.impl :refer [destroy invoke load-pod processor]]
   [babashka.pods.impl.resolver :as resolver]
   [clojure.java.io :as io]
   [clojure.test :refer [deftest is testing]])
  (:import [java.util.zip ZipEntry ZipOutputStream]))

(defn- temp-dir []
  (.toFile (java.nio.file.Files/createTempDirectory
            "pods-test" (into-array java.nio.file.attribute.FileAttribute []))))

(defn- pod-zip [dir]
  (let [zip (io/file dir "test-pod.zip")]
    (with-open [zos (ZipOutputStream. (io/output-stream zip))]
      (.putNextEntry zos (ZipEntry. "test-pod"))
      (.write zos (.getBytes "#!/bin/sh\nexec clojure -M:test-pod \"$@\"\n"))
      (.closeEntry zos))
    zip))

(defn- manifest-resource-fn [dir manifest]
  (let [f (io/file dir "manifest.edn")
        path (str resolver/manifest-prefix "/org.babashka/classpath-test-pod/0.0.1/manifest.edn")]
    (spit f (pr-str manifest))
    (fn [p] (when (= path p) (io/as-url f)))))

(defn- manifest [zip artifact-keys]
  {:pod/name 'org.babashka/classpath-test-pod
   :pod/version "0.0.1"
   :pod/artifacts [(merge {:os/name ".*"
                           :os/arch ".*"
                           :artifact/url (str (io/as-url zip))
                           :artifact/executable "test-pod"}
                          artifact-keys)]})

(deftest classpath-manifest-test
  (let [dir (temp-dir)
        zip (pod-zip dir)]
    (testing "a classpath manifest with :artifact/hash loads the pod"
      (let [resource-fn (manifest-resource-fn
                         dir (manifest zip {:artifact/hash (str "sha256:" (resolver/sha256 zip))}))
            pod (load-pod 'org.babashka/classpath-test-pod
                          {:version "0.0.1"
                           :force true
                           :resource-fn resource-fn
                           :resolve identity})
            _ (future (processor pod))]
        (is (= 6 (invoke pod 'pod.test-pod/add-sync [4 2] {})))
        (destroy (:pod-id pod))))
    (testing "a classpath manifest with a wrong :artifact/hash throws"
      (let [resource-fn (manifest-resource-fn
                         dir (manifest zip {:artifact/hash "sha256:AAAA"}))]
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Wrong SHA-256"
                              (load-pod 'org.babashka/classpath-test-pod
                                        {:version "0.0.1"
                                         :force true
                                         :resource-fn resource-fn
                                         :resolve identity})))))
    (testing "a classpath manifest without :artifact/hash throws"
      (let [resource-fn (manifest-resource-fn dir (manifest zip nil))]
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Missing :artifact/hash"
                              (load-pod 'org.babashka/classpath-test-pod
                                        {:version "0.0.1"
                                         :resource-fn resource-fn
                                         :resolve identity})))))))
