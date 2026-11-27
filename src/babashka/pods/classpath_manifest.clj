(ns babashka.pods.classpath-manifest
  {:no-doc true}
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]))

;; Classpath discovery of pod manifests (babashka#1291).
;;
;; A library that needs a pod can ship a "wrapper" that contains, next to its
;; code, a pod manifest as a classpath resource at:
;;
;;   META-INF/babashka/pods/manifests/<fully.qualified.pod-name>/manifest.edn
;;
;; The manifest reuses the pod-registry manifest format (keys: :pod/name,
;; :pod/version, :pod/artifacts with :artifact/url, :artifact/executable and
;; optional :artifact/hash per artifact). When a manifest is found on the
;; classpath, the pod executable can be downloaded (or copied, for local
;; file: URLs) without the consumer having to know about the pod or declare it
;; in bb.edn.
;;
;; In babashka, io/resource is bound to babashka.impl.classpath/resource,
;; which searches the (dynamically extended) classpath loader. In the JVM and
;; sci contexts it is clojure.java.io/resource as usual. Either way this finds
;; resources that were added via babashka.classpath/add-classpath / tools.deps.

(def manifest-resource-path-prefix "META-INF/babashka/pods/manifests/")

(defn manifest-resource-path
  "Returns the classpath resource path of the manifest for the pod with
  fully qualified name `pod-name` (a symbol or string)."
  [pod-name]
  (str manifest-resource-path-prefix (str pod-name) "/manifest.edn"))

(defn find-manifest-url
  "Looks up the pod manifest resource for `pod-name` (a symbol or string) on
  the classpath. Returns a java.net.URL or nil."
  [pod-name]
  (let [path (manifest-resource-path pod-name)]
    (or (io/resource path)
        ;; fallback for plain-JVM hosts where io/resource is bound to the
        ;; application classloader: consult the thread's context classloader
        (try
          (when-let [loader (.getContextClassLoader (Thread/currentThread))]
            (.getResource loader path))
          (catch Exception _ nil)))))

(defn read-manifest-url
  "Reads and EDN-parses the pod manifest at URL `url`."
  [^java.net.URL url]
  (edn/read-string (slurp url)))

(defn find-manifest
  "Returns the manifest (as EDN data) for pod `pod-name` that is available on
  the classpath, or nil when no manifest was found."
  [pod-name]
  (when-let [url (find-manifest-url pod-name)]
    (read-manifest-url url)))
