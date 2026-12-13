(ns upbge-jolt.bpy-test
  "The ergonomic REPL surface over the bridge: keyword access, keyword
  lookup, threading helpers. Against the mock shim."
  (:require [jolt.ffi :as ffi]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [upbge-jolt.bpy :as bpy]
            [upbge-jolt.bridge :as b]
            [upbge-jolt.tick-pump :as pump]))

(defn reset-mock [f]
  (b/reset-host!)
  (f))

(use-fixtures :once pump/fixture)
(use-fixtures :each reset-mock)

(deftest objects-and-scene
  (testing "scene objects list by name"
    (is (= ["Cube" "Lamp"] (map bpy/name-of (bpy/objects)))))
  (testing "object lookup by name"
    (is (= "Cube" (bpy/name-of (bpy/object "Cube"))))
    (is (nil? (bpy/object "Nope"))))
  (testing "active-object style accessors"
    (is (map? (bpy/scene)))
    (is (= ["Cube" "Lamp"] (mapv bpy/name-of (bpy/objects))))))

(deftest keyword-property-access
  (let [cube (bpy/object "Cube")]
    (testing "get by keyword"
      (is (= "Cube" (bpy/get cube :name)))
      (is (= [1.0 2.0 3.0] (bpy/get cube :location)))
      (is (= 7 (bpy/get cube :pass_index))))
    (testing "set by keyword"
      (bpy/put! cube :location [9 8 7])
      (is (= [9.0 8.0 7.0] (bpy/get cube :location))))
    (testing "nested pointer traversal"
      (is (= 9 (count (bpy/get-in cube [:data :vertices])))))))

(deftest transform-helpers
  (let [cube (bpy/object "Cube")]
    (testing "world position vector"
      (is (= [1.0 2.0 3.0] (bpy/pos cube))))
    (testing "move! and its round-trip"
      (bpy/move! cube [5 6 7])
      (is (= [5.0 6.0 7.0] (bpy/pos cube))))
    (testing "translate! adds"
      (bpy/translate! cube [1 1 1])
      (is (= [6.0 7.0 8.0] (bpy/pos cube))))))

(deftest add-object
  (testing "add! builds a mesh object, links it, and carries geometry"
    (let [obj (bpy/add! "Quad" [[0 0 0] [1 0 0] [0 1 0] [1 1 0]]
                         [[0 1 2] [1 3 2]])]
      (is (map? obj))
      (is (= "Quad" (bpy/name-of obj)))
      (is (= ["Cube" "Lamp" "Quad"] (mapv bpy/name-of (bpy/objects))))
      (is (= 12 (count (bpy/get (bpy/get obj :data) :vertices)))))))

(deftest link-unlink
  (testing "link! is idempotent, unlink! removes"
    (let [obj (bpy/add! "Tmp" [[0 0 0] [1 0 0] [0 1 0]] [[0 1 2]])]
      (bpy/link! obj)
      (is (= ["Cube" "Lamp" "Tmp"] (mapv bpy/name-of (bpy/objects))))
      (bpy/unlink! obj)
      (is (= ["Cube" "Lamp"] (mapv bpy/name-of (bpy/objects)))))))

(deftest ops-with-properties
  (testing "ops forwards properties to the operator"
    (is (true? (bpy/ops "mesh.primitive_cube_add" {:location [1 2 3]})))
    (is (= [1.0 2.0 3.0] (bpy/pos (last (bpy/objects)))))))

(ffi/defcfn set-kx-running! "ujs_test_set_kx_running" [:bool] :void)

(deftest viewport-refused-during-a-game
  (testing "the viewport is the running game's canvas: changing it is refused"
    (set-kx-running! true)
    (try
      (is (thrown-with-msg? Exception #"while a game is running"
            (bpy/viewport! {:shading "RENDERED"})))
      (finally (set-kx-running! false)))))

(deftest scene-structure-refused-during-a-game
  (testing "a game's objects are fixed when it starts: adding or removing one
            leaves the renderer pointing at an object it no longer owns"
    (let [cube (bpy/object "Cube")]
      (set-kx-running! true)
      (try
        (is (thrown-with-msg? Exception #"while a game is running"
              (bpy/add! "Mid" [[0 0 0] [1 0 0] [1 1 0]] [[0 1 2]])))
        (is (thrown-with-msg? Exception #"while a game is running"
              (bpy/add-object! "Mid" nil)))
        (is (thrown-with-msg? Exception #"while a game is running"
              (bpy/link! cube)))
        (is (thrown-with-msg? Exception #"while a game is running"
              (bpy/unlink! cube)))
        (is (thrown-with-msg? Exception #"while a game is running"
              (bpy/delete! cube)))
        (finally (set-kx-running! false)))
      (testing "and allowed again once the game ends"
        (is (some? (bpy/add! "Mid" [[0 0 0] [1 0 0] [1 1 0]] [[0 1 2]])))))))
