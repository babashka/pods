(ns tasks
  (:require [babashka.tasks :refer [run shell]]))

(defn publish
  "Publish to clojars, then push."
  {:org.babashka/cli {:spec {:bump {:coerce :boolean
                                    :desc "Run bump-release first"}}}}
  [{:keys [bump]}]
  (when bump
    (run 'bump-release))
  ((requiring-resolve 'build/deploy) {})
  (shell "git push"))
