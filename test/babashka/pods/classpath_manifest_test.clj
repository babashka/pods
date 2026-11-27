(ns babashka.pods.classpath-manifest-test
  (:require
   [babashka.fs :as fs]
   [babashka.pods.classpath-manifest :as cm]
   [babashka.pods.impl :as impl]
   [clojure.test :refer [deftest is testing]])
  (:import [java.net URL URLClassLoader]))

(set! *warn-on-reflection* true)

(defn- wrapper-dir
  "Creates a fake wrapper library directory containing:
   - a pod manifest resource at the well-known META-INF path for
     test/classpath-pod, whose artifact is a file: URL pointing to an
     executable shell script
   - the executable itself (a shell script that runs the fake pod via clj)
   Returns the directory path."
  []
  (let [dir (fs/create-temp-dir {:prefix "bb1291-wrapper"})
        manifest-dir (fs/create-dirs
                       (fs/file dir "META-INF" "babashka" "pods" "manifests"
                                "test" "classpath-pod"))
        bin-dir (fs/create-dirs (fs/file dir "bin"))
        ^java.io.File script (fs/file bin-dir "classpath-pod")
        test-pod-dir (System/getProperty "user.dir") ;; pods repo checkout
        manifest-file (fs/file manifest-dir "manifest.edn")]
    (spit script
          (str "#!/bin/sh\n"
               "cd \"" test-pod-dir "\"\n"
               "exec clojure -M:classpath-pod \"$@\"\n"))
    (.setExecutable script true)
    (spit manifest-file
          {:pod/name 'test/classpath-pod
           :pod/version "0.0.1"
           :pod/namespaces '[test.classpath-pod]
           :pod/artifacts
           [{:os/name (System/getProperty "os.name")
             :os/arch (System/getProperty "os.arch")
             :artifact/url (str "file://" (.getAbsolutePath script))
             :artifact/executable "classpath-pod"}]})
    dir))

(defmacro with-wrapper-classpath
  "Evaluates body with `dir` present as a classpath resource root (via the
  thread's context classloader, the fallback used by
  babashka.pods.classpath-manifest/find-manifest-url)."
  [dir & body]
  `(let [dir# ~dir
         url# (URL. (str "file://" (.getAbsolutePath (fs/file ~dir)) "/"))
         loader# (URLClassLoader. (into-array URL [url#])
                                  (.getContextClassLoader (Thread/currentThread)))
         thread# (Thread/currentThread)]
     (.setContextClassLoader thread# loader#)
     (try ~@body
          (finally
            (.setContextClassLoader thread# (.getParent loader#))))))

(deftest manifest-resource-path-test
  (is (= "META-INF/babashka/pods/manifests/test/classpath-pod/manifest.edn"
         (cm/manifest-resource-path 'test/classpath-pod)))
  (is (= "META-INF/babashka/pods/manifests/io.github.babashka/fswatcher/manifest.edn"
         (cm/manifest-resource-path 'io.github.babashka/fswatcher))))

(deftest find-manifest-test
  (let [dir (wrapper-dir)]
    (with-wrapper-classpath dir
      (testing "manifest is discovered on the classpath"
        (is (some? (cm/find-manifest-url 'test/classpath-pod)))
        (let [m (cm/find-manifest 'test/classpath-pod)]
          (is (= 'test/classpath-pod (:pod/name m)))
          (is (= "0.0.1" (:pod/version m)))
          (is (= '[test.classpath-pod] (:pod/namespaces m)))))
      (testing "absent manifest returns nil"
        (is (nil? (cm/find-manifest 'test/does-not-exist)))))))

(deftest load-pod-from-classpath-manifest-test
  (testing "load-pod with a bare symbol resolves via a classpath manifest"
    (let [dir (wrapper-dir)]
      (with-wrapper-classpath dir
        (let [pod (impl/load-pod 'test/classpath-pod)
              _ (future (impl/processor pod))]
          (try
            (is (= "hello from classpath pod, args: [\"world\"]"
                   (impl/invoke pod 'test.classpath-pod/greet ["world"] {})))
            (finally
              (impl/destroy (:pod-id pod)))))))))

(deftest no-manifest-error-test
  (testing "without a manifest, the old error is preserved"
    (is (thrown-with-msg? IllegalArgumentException
                          #"Version or path must be provided"
                          (impl/load-pod 'test/not-on-classpath)))))
