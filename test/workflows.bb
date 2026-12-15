#!/usr/bin/env bb

(ns workflows
  "A run of the workflows of this repository on your own computer, without
  GitHub: bb test/workflows.bb [the address of a DanNet site]

  A bare repository in a temporary folder stands in for GitHub. It gets a
  copy of this folder without its change files, and each pull request is a
  branch that is pushed to refs/pull/<number>/head, as GitHub names one.
  The check runs the steps of check.yml as the main branch has them, in a
  new checkout, and a merge runs those of merge.yml. A DanNet site on this
  computer answers the check in place of wordnet.dk.

  The steps that are scripts run as they are written. A step that uses an
  action is skipped, except for the checkout, since this computer has Java
  and Clojure already. So the run says nothing about those actions, and
  nothing about what only GitHub decides: when a workflow starts, what its
  token may do and which pull requests can be merged."
  (:require [babashka.fs :as fs]
            [babashka.http-client :as http]
            [babashka.process :as process]
            [clj-yaml.core :as yaml]
            [clojure.string :as str]))

(def root
  "The folder of this repository."
  (fs/parent (fs/parent (fs/absolutize *file*))))

(def check-url
  "The address of the check of the DanNet site that answers this run."
  (str (or (first *command-line-args*) "http://localhost:3456")
       "/dannet/edit/check"))

(def scratch
  "The temporary folder of this run, which is deleted at its end."
  (fs/create-temp-dir {:prefix "workflows"}))

(def origin
  "The bare repository that stands in for GitHub."
  (str (fs/path scratch "origin.git")))

(def curator
  "A clone that makes the pull requests and the merges."
  (str (fs/path scratch "curator")))

(def checkout
  "The checkout that a workflow runs in, made anew for each run."
  (str (fs/path scratch "checkout")))

(def runner-env
  "What a step is run with. A runner of GitHub has no git identity, so a
  step that commits has to set one."
  {"CHECK_URL"           check-url
   "GIT_CONFIG_GLOBAL"   "/dev/null"
   "GIT_CONFIG_NOSYSTEM" "1"
   "GIT_CONFIG_COUNT"    "1"
   "GIT_CONFIG_KEY_0"    "user.useConfigOnly"
   "GIT_CONFIG_VALUE_0"  "true"})

(defn sh
  "Run the command `args` in `dir` with `env` added to the environment.
  Returns its :exit status and its :out, with what it wrote as errors."
  [dir env & args]
  (-> (process/process args {:dir dir :extra-env env :out :string :err :out})
      deref
      (select-keys [:exit :out])))

(defn git!
  "The output of git with `args` in `dir`. Throws when git fails."
  [dir & args]
  (let [identity {"GIT_AUTHOR_NAME"     "A curator"
                  "GIT_AUTHOR_EMAIL"    "curator@example.org"
                  "GIT_COMMITTER_NAME"  "A curator"
                  "GIT_COMMITTER_EMAIL" "curator@example.org"}
        {:keys [exit out]} (apply sh dir identity "git" args)]
    (when-not (zero? exit)
      (throw (ex-info (str "git " (str/join " " args) " failed:\n" out) {})))
    out))

(defn seed!
  "Make the repository that stands in for GitHub, with this folder as its
  main branch, without change files and without merged.edn, as before its
  first merge."
  []
  (git! (str scratch) "init" "--quiet" "--bare" "--initial-branch=main" origin)
  (git! (str scratch) "clone" "--quiet" (str "file://" origin) curator)
  (doseq [path  (fs/list-dir root)
          :when (not (#{".git" ".cpcache"} (fs/file-name path)))]
    (if (fs/directory? path)
      (fs/copy-tree path (fs/path curator (fs/file-name path)))
      (fs/copy path curator)))
  (run! fs/delete (concat (fs/glob curator "changes/**.edn")
                          (fs/glob curator "released/**.edn")))
  (fs/delete-if-exists (fs/path curator "merged.edn"))
  (git! curator "checkout" "--quiet" "-B" "main")
  (git! curator "add" "--all")
  (git! curator "commit" "--quiet" "-m" "The repository")
  (git! curator "push" "--quiet" "origin" "main"))

(defn pull-request!
  "Make or update pull request `n`: a branch off main with the `files`, a
  map of a path to its text, or to nil for a file that is deleted."
  [n files]
  (git! curator "fetch" "--quiet" "origin")
  (git! curator "checkout" "--quiet" "-B" (str "pr-" n) "origin/main")
  (doseq [[path text] files
          :let [file (fs/path curator path)]]
    (if text
      (do (fs/create-dirs (fs/parent file))
          (spit (str file) text))
      (fs/delete file)))
  (git! curator "add" "--all")
  (git! curator "commit" "--quiet" "--allow-empty" "-m" (str "Pull request " n))
  (git! curator "push" "--quiet" "--force" "origin"
        (str "HEAD:refs/pull/" n "/head")))

(defn expand
  "The `text` of a workflow with each ${{ }} expression as its value in
  the `context`, a map of an expression to a value. Throws on an expression
  that the context doesn't have, since this run would get it wrong."
  [context text]
  (str/replace (str text) #"\$\{\{\s*(.+?)\s*\}\}"
               (fn [[_ expression]]
                 (or (get context expression)
                     (throw (ex-info (str "This run has no value for ${{ "
                                          expression " }}")
                                     {}))))))

(defn clone!
  "Check out the main branch as actions/checkout does, with the last
  `depth` commits, or with them all when it is 0."
  [depth]
  (fs/delete-tree checkout)
  (apply git! (str scratch) "clone" "--quiet"
         (concat (when (pos? depth) ["--depth" (str depth)])
                 [(str "file://" origin) checkout])))

(defn run-workflow
  "Run the steps of the job of the workflow `file`, as the main branch has
  it, with the `context` of its expressions. Returns what the steps wrote
  as :out, and the name of the step that :failed, if one did."
  [file context]
  (let [text   (git! origin "show" (str "main:.github/workflows/" file))
        steps  (-> (yaml/parse-string text) :jobs vals first :steps)
        output (str (fs/path scratch "output"))
        script (str (fs/path scratch "step.sh"))]
    (loop [[{:keys [uses run env id name with] :as step} & more] steps
           context context
           out     ""]
      (cond
        (nil? step)
        {:out out}

        (some-> uses (str/starts-with? "actions/checkout@"))
        (do (clone! (get with :fetch-depth 1))
            (recur more context out))

        uses
        (recur more context out)

        :else
        (let [env' (into {"GITHUB_OUTPUT" output}
                         (for [[k v] env]
                           [(clojure.core/name k) (expand context v)]))
              _    (spit output "")
              _    (spit script (expand context run))
              ;; the shell that GitHub runs a step with
              {:keys [exit] said :out}
              (sh checkout (merge runner-env env')
                  "bash" "--noprofile" "--norc" "-eo" "pipefail" script)
              outputs (for [[_ k v] (re-seq #"(?m)^([^=\n]+)=(.*)$"
                                            (slurp output))]
                        [(str "steps." id ".outputs." k) v])]
          (if (zero? exit)
            (recur more (into context outputs) (str out said))
            {:failed name :out (str out said)}))))))

(defn check!
  "Run the check of pull request `n`, as when it is opened or updated."
  [n]
  (run-workflow "check.yml" {"github.event.pull_request.number" (str n)}))

(defn merge!
  "Merge pull request `n` into main as the merge button does, and run the
  merge workflow, as the push to main starts it."
  [n]
  (git! curator "fetch" "--quiet" "origin")
  (git! curator "checkout" "--quiet" "-B" "main" "origin/main")
  (git! curator "fetch" "--quiet" "origin" (str "refs/pull/" n "/head"))
  (git! curator "merge" "--quiet" "--no-ff" "-m" (str "Merge pull request " n)
        "FETCH_HEAD")
  (git! curator "push" "--quiet" "origin" "main")
  (run-workflow "merge.yml" {}))

(defn on-main
  "The text of the file at `path` on the main branch."
  [path]
  (git! origin "show" (str "main:" path)))

(defn lexfile
  "The text of a change file that changes the lexicographer file of the dog
  synset to `value`."
  [value]
  (str "[{:retract #{[:dn/synset-3047 :wn/lexfile \"noun.animal\"]}\n"
       "  :add     #{[:dn/synset-3047 :wn/lexfile \"" value "\"]}}]\n"))

(defn new-sense
  "The text of a change file that makes a new sense of the word hund in the
  dog synset, with the `label`."
  [label]
  (str "[{:add #{[:dn/new-sense-1 :rdf/type :ontolex/LexicalSense]\n"
       "         [:dn/new-sense-1 :rdfs/label #rdf/langstring [\"" label
       "\" \"da\"]]\n"
       "         [:dn/synset-3047 :ontolex/lexicalizedSense :dn/new-sense-1]\n"
       "         [:dn/word-11021628 :ontolex/sense :dn/new-sense-1]}}]\n"))

(def definition
  "The text of a change file that gives the dog synset one more definition.
  It is the file of the cases that stop before the site is asked, or that
  the site refuses for another reason."
  (str "[{:add #{[:dn/synset-3047 :skos/definition"
       " #rdf/langstring [\"en prøve\" \"da\"]]}}]\n"))

(def release
  "The newest release that this folder has a folder for in released/, which
  merged.edn has to name."
  (->> (fs/list-dir (fs/path root "released"))
       (filter fs/directory?)
       (map fs/file-name)
       sort
       last))

(def results
  "Whether each case so far went as expected."
  (atom []))

(defn expect!
  "Note whether the `run` of a workflow went as expected for the case that
  `what` describes: with nil for `stops` it passes, and otherwise it fails
  with output that the pattern `stops` finds. `holds?` is a further check."
  ([what stops run]
   (expect! what stops run true))
  ([what stops {:keys [failed out] :as run} holds?]
   (let [ok? (boolean (and holds?
                           (if stops
                             (and failed (re-find stops out))
                             (not failed))))]
     (println (if ok? "ok   " "WRONG") what)
     (when-not ok?
       (println (str/replace (str "expected: " (or stops "a pass") "\n"
                                  "failed at: " (or failed "nothing") "\n"
                                  out)
                             #"(?m)^" "      ")))
     (swap! results conj ok?))))

(defn refused!
  "Expect the check of a pull request `n` with the `files` to stop with
  output that the pattern `stops` finds, for the case that `what` describes."
  [what n stops files]
  (pull-request! n files)
  (expect! what stops (check! n)))

(def one-file
  "What the check says to a pull request that isn't one new change file."
  #"adds one new change file")

(defn run-cases!
  "Run the cases in order. Each builds on the pull requests and the merges
  before it, as the repository on GitHub would."
  []
  (println "\nPull requests that the check lets through")
  (pull-request! 1 {"changes/2000-01-01T0900-lexfile.edn" (lexfile "noun.Tops")})
  (expect! "one new change file" nil (check! 1))
  (pull-request! 2 {"changes/2000-01-01T0910-sense.edn" (new-sense "hund_§8")})
  (expect! "a file with a new entry" nil (check! 2))
  (pull-request! 3 {"changes/2000-01-01T0920-lexfile.edn" (lexfile "noun.person")})
  (expect! "a second change to the same value, while the first isn't merged"
           nil (check! 3))
  (pull-request! 5 {"changes/2000-01-01T0940-sense.edn" (new-sense "hund_§7")})
  (expect! "one more file, which is checked again after the merges" nil
           (check! 5))

  (println "\nPull requests that touch more than one new change file")
  (refused! "a change file and the README" 10 one-file
            {"changes/2000-01-01T1000-a.edn" definition
             "README.md"                      "Mine now\n"})
  (refused! "a change file and a workflow that lets everything through" 11
            one-file
            {"changes/2000-01-01T1000-a.edn" definition
             ".github/workflows/check.yml"
             "on: pull_request_target\njobs: {check: {runs-on: ubuntu-latest, steps: [{run: 'true'}]}}\n"})
  (refused! "a file outside changes/" 12 one-file
            {"released/2000-01-01T1000-a.edn" definition})
  (refused! "a file in a folder of changes/" 13 one-file
            {"changes/more/2000-01-01T1000-a.edn" definition})
  (refused! "a file name with a space" 14 one-file
            {"changes/2000-01-01T1000 a.edn" definition})
  (refused! "two change files" 15 one-file
            {"changes/2000-01-01T1000-a.edn" definition
             "changes/2000-01-01T1001-b.edn" definition})
  (refused! "nothing" 16 one-file {})

  (println "\nChange files that the check refuses")
  (refused! "a name that isn't the time of the file" 20
            #"has to be the time that it was saved at"
            {"changes/my-changes.edn" definition})
  (refused! "a text that isn't a change file" 21 #"isn't a change file"
            {"changes/2000-01-01T1000-a.edn" "not a change file {"})
  (refused! "a change of the wrong form" 22
            #"Not a valid change: not-a-predicate"
            {"changes/2000-01-01T1000-a.edn" "[{:add #{[:dn/synset-3047 5 \"x\"]}}]"})
  (refused! "a change that the data has moved away from" 23
            #"doesn't have what this change removes"
            {"changes/2000-01-01T1000-a.edn"
             "[{:retract #{[:dn/synset-3047 :wn/lexfile \"noun.nope\"]}}]"})
  (refused! "a change that breaks a rule, with the rule that only warns too"
            24 #"(?s)::warning file=.*::error file=\S+::dn:new-synset-1: "
            {"changes/2000-01-01T1000-a.edn"
             "[{:add #{[:dn/new-synset-1 :rdf/type :ontolex/LexicalConcept]}}]"})
  (refused! "a temporary ID that the merge couldn't give a permanent one" 25
            #"Not a valid change: not-a-temporary-id"
            {"changes/2000-01-01T1000-a.edn"
             "[{:add #{[:dn/new-1 :rdfs/label \"x\"]}}]"})
  (with-redefs [runner-env (assoc runner-env "CHECK_URL" "http://127.0.0.1:1/")]
    (expect! "a site that can't be reached" #"The site gave no answer"
             (check! 1)))

  (println "\nMerges")
  (expect! "the first file: merged.edn has its change" nil (merge! 1)
           (str/includes? (on-main "merged.edn") "noun.Tops"))
  (expect! "and names the release and the file" nil {}
           (and (str/includes? (on-main "merged.edn")
                               (str ":release " (pr-str release)))
                (str/includes? (on-main "merged.edn")
                               "{:name \"2000-01-01T0900-lexfile.edn\", :changes 1}")))
  (expect! "a file with a new entry: the entry gets its permanent ID" nil
           (merge! 2)
           (and (str/includes? (on-main "changes/2000-01-01T0910-sense.edn")
                               ":dn/sense-e1")
                (str/includes? (on-main "merged.edn") ":dn/sense-e1")
                (not (str/includes? (on-main "merged.edn") "new-sense"))))
  (pull-request! 4 {"changes/2000-01-01T0930-sense.edn" (new-sense "hund_§9")})
  (expect! "a second new entry is checked on top of the first" nil (check! 4))
  (expect! "and its ID counts on" nil (merge! 4)
           (str/includes? (on-main "changes/2000-01-01T0930-sense.edn")
                          ":dn/sense-e2"))

  (println "\nPull requests after the merges")
  (refused! "a change to a merged file" 30 one-file
            {"changes/2000-01-01T0900-lexfile.edn" definition})
  (refused! "the removal of a merged file" 31 one-file
            {"changes/2000-01-01T0900-lexfile.edn" nil})
  (refused! "a name that sorts before a merged file" 32
            #"has to sort after 2000-01-01T0930-sense.edn"
            {"changes/1999-01-01T1000-a.edn" definition})

  ;; its branch is behind main by then, which a checkout without the whole
  ;; history can't compare with
  (expect! "a pull request from before the merges, with a change of its own"
           nil (check! 5))

  (println "\nThe change files of this folder, each on top of the ones before")
  (doseq [[n file] (map vector (iterate inc 40)
                        (sort-by str (fs/glob root "changes/*.edn")))
          :let [path (str "changes/" (fs/file-name file))]]
    (pull-request! n {path (slurp (str file))})
    (expect! path nil (check! n))
    (expect! "and its merge" nil (merge! n)))

  (println "\nA check that is older than a merge")
  (expect! "the second change to the same value no longer passes" #"doesn't have what this change removes"
           (check! 3))
  (expect! "but nothing stops its merge, which only reads the files" nil
           (merge! 3))
  (refused! "and then no pull request passes, since the merged changes can't be made"
            33 #"doesn't have what this change removes"
            {"changes/2000-01-01T1000-a.edn" definition}))

(when (= *file* (System/getProperty "babashka.file"))
  (when-not (= 200 (try
                     (:status (http/post check-url
                                         {:body    "[]"
                                          :headers {"Content-Type" "application/edn"
                                                    "Accept"       "application/edn"}
                                          :throw   false}))
                     (catch Exception _)))
    (println "No DanNet site answers at" check-url)
    (System/exit 1))
  (try
    (seed!)
    (run-cases!)
    (finally
      (fs/delete-tree scratch)))
  (let [wrong (count (remove true? @results))]
    (println (str "\n" (count @results) " cases, " wrong " wrong"))
    (System/exit (if (zero? wrong) 0 1))))
