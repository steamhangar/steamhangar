package main

import (
	"bytes"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"reflect"
	"strings"
	"testing"
)

// WP FINISH-AGENT-1 (ADR-0032): app_states from the manifests on disk to the
// request body. Invented apps only.

// libraryWith creates a Steam library holding the named shared fixtures
// (agent/tests/fixtures), keyed by app id.
func libraryWith(t *testing.T, fixtures map[string]string) string {
	t.Helper()
	root := emptyLibraryRoot(t)
	for appid, name := range fixtures {
		data, err := os.ReadFile(filepath.Join("..", "..", "..", "tests", "fixtures", name))
		if err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(filepath.Join(root, "steamapps", "appmanifest_"+appid+".acf"), data, 0o644); err != nil {
			t.Fatal(err)
		}
	}
	return root
}

var unfinishedFixtures = map[string]string{
	"999001": "appmanifest_installed.acf",
	"999021": "appmanifest_new_download.acf",
	"999022": "appmanifest_update_running.acf",
	"999023": "appmanifest_no_name.acf",
	"999099": "appmanifest_corrupt.acf",
}

func TestRun_OneShotSendsAppStates(t *testing.T) {
	srv, captured := presenceServer(t, false)
	var stdout, stderr bytes.Buffer
	if code := run(runReportArgs(srv.URL, libraryWith(t, unfinishedFixtures)), &stdout, &stderr); code != 0 {
		t.Fatalf("exit code = %d, stderr=%s", code, stderr.String())
	}
	body := captured.all()[0]
	if want := []any{999001.0, 999022.0}; !reflect.DeepEqual(body["appids"], want) {
		t.Errorf("appids = %v, want %v", body["appids"], want)
	}
	want := []any{
		map[string]any{"appid": 999021.0, "state_flags": 1026.0, "bytes_total": 7000000000.0},
		map[string]any{"appid": 999022.0, "state_flags": 1030.0, "bytes_total": 250000000.0},
		map[string]any{"appid": 999023.0, "state_flags": 1026.0, "bytes_total": 7000000001.0},
	}
	if !reflect.DeepEqual(body["app_states"], want) {
		t.Errorf("app_states = %v, want %v", body["app_states"], want)
	}
	if !strings.Contains(stderr.String(), "app_states_count=3") {
		t.Errorf("stderr lacks app_states_count=3: %s", stderr.String())
	}
}

func TestRun_FullyInstalledLibrarySendsNoAppStates(t *testing.T) {
	srv, captured := presenceServer(t, false)
	var stdout, stderr bytes.Buffer
	root := libraryWith(t, map[string]string{"999001": "appmanifest_installed.acf"})
	if code := run(runReportArgs(srv.URL, root), &stdout, &stderr); code != 0 {
		t.Fatalf("exit code = %d, stderr=%s", code, stderr.String())
	}
	body := captured.all()[0]
	if _, ok := body["app_states"]; ok || !reflect.DeepEqual(body["appids"], []any{999001.0}) {
		t.Errorf("body = %v, want appids [999001] and no app_states", body)
	}
}

// Against a server that knows everything but app_states the run succeeds,
// and the log says that the states were not taken.
func TestRun_ServerWithoutAppStatesStillTakesTheReport(t *testing.T) {
	requests := 0 // requests are sequential
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		requests++
		raw, _ := io.ReadAll(r.Body)
		var body map[string]any
		_ = json.Unmarshal(raw, &body)
		if _, ok := body["app_states"]; ok {
			w.WriteHeader(http.StatusUnprocessableEntity)
			_, _ = w.Write([]byte(`{"detail":[{"type":"extra_forbidden","loc":["body","app_states"],"msg":"x","input":null}]}`))
			return
		}
		_, _ = w.Write([]byte(`{"client_id":"pc","received":2,"added":[],"removed":[],"first_report":false}`))
	}))
	defer srv.Close()

	var stdout, stderr bytes.Buffer
	if code := run(runReportArgs(srv.URL, libraryWith(t, unfinishedFixtures)), &stdout, &stderr); code != 0 {
		t.Fatalf("exit code = %d, stderr=%s", code, stderr.String())
	}
	if requests != 2 {
		t.Errorf("server saw %d request(s), want 2", requests)
	}
	if !strings.Contains(stderr.String(), "does not know app_states yet") {
		t.Errorf("stderr does not say that app_states were left out: %s", stderr.String())
	}
}
