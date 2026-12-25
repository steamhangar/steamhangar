package acf

import (
	"errors"
	"os"
	"path/filepath"
	"reflect"
	"strings"
	"testing"
)

// WP FINISH-AGENT-1 (ADR-0032): what the parser and the discovery hand to
// app_states. Invented apps only.

func readFixture(t *testing.T, name string) string {
	t.Helper()
	data, err := os.ReadFile(fixture(name))
	if err != nil {
		t.Fatal(err)
	}
	return string(data)
}

func placeManifest(t *testing.T, steamappsDir, appid, content string) {
	t.Helper()
	if err := os.MkdirAll(steamappsDir, 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(steamappsDir, "appmanifest_"+appid+".acf"), []byte(content), 0o644); err != nil {
		t.Fatal(err)
	}
}

func TestBytesToDownloadIsRead(t *testing.T) {
	cases := []struct {
		fixture string
		flags   int
		bytes   int
	}{
		{"appmanifest_new_download.acf", 1026, 7000000000},
		{"appmanifest_update_running.acf", 1030, 250000000},
	}
	for _, c := range cases {
		app, err := ParseAppManifestFile(fixture(c.fixture), fakeLibrary)
		if err != nil {
			t.Fatalf("%s: %v", c.fixture, err)
		}
		if app.StateFlags != c.flags || app.BytesToDownload == nil || *app.BytesToDownload != c.bytes {
			t.Errorf("%s: StateFlags = %d, BytesToDownload = %v, want %d and %d",
				c.fixture, app.StateFlags, app.BytesToDownload, c.flags, c.bytes)
		}
	}
}

func TestUnusableBytesToDownloadIsToleratedAsNil(t *testing.T) {
	for _, field := range []string{
		``,
		`"BytesToDownload" ""`,
		`"BytesToDownload" "-1"`,
		`"BytesToDownload" "12x"`,
		`"BytesToDownload" "` + hugeDigitString + `"`,
		`"BytesToDownload" { "x" "1" }`,
	} {
		app, err := ParseAppManifest(`"AppState" { "appid" "999024" "name" "G" "StateFlags" "1026" `+field+` }`, fakeLibrary)
		if err != nil {
			t.Fatalf("%q: %v", field, err)
		}
		if app.BytesToDownload != nil {
			t.Errorf("%q: BytesToDownload = %d, want nil", field, *app.BytesToDownload)
		}
	}
}

// The exported parser still refuses a manifest without a name.
func TestParseAppManifestStillRequiresAName(t *testing.T) {
	_, err := ParseAppManifestFile(fixture("appmanifest_no_name.acf"), fakeLibrary)
	if !isParseError(err) || !strings.Contains(err.Error(), "'name'") {
		t.Fatalf("err = %v, want the missing-name ParseError", err)
	}
}

func TestDiscoverKeepsAnUnnamedManifestApart(t *testing.T) {
	lib := t.TempDir()
	steamapps := filepath.Join(lib, "steamapps")
	writeLibraryFolders(t, steamapps, lib, nil)
	writeManifest(t, steamapps, "999001", "Installed", 4, 1)
	placeManifest(t, steamapps, "999023", readFixture(t, "appmanifest_no_name.acf"))

	d := Discover(lib)
	if got := appIDSet(d.Apps); !reflect.DeepEqual(got, map[string]bool{"999001": true}) {
		t.Errorf("Apps = %v, want only 999001", got)
	}
	if len(d.Unnamed) != 1 || d.Unnamed[0].AppID != "999023" || d.Unnamed[0].StateFlags != 1026 ||
		d.Unnamed[0].BytesToDownload == nil || *d.Unnamed[0].BytesToDownload != 7000000001 {
		t.Errorf("Unnamed = %+v, want 999023 with 1026 and its bytes", d.Unnamed)
	}
	if !anyWarningContains(d.Warnings, "appmanifest_999023.acf has no 'name'") {
		t.Errorf("Warnings = %v, want the missing name explained", d.Warnings)
	}
}

func TestDiscoverUnnamedDoesNotHideACompleteManifestInAnotherLibrary(t *testing.T) {
	tmp := t.TempDir()
	first, second := filepath.Join(tmp, "first"), filepath.Join(tmp, "second")
	writeLibraryFolders(t, filepath.Join(first, "steamapps"), first, []string{second})
	placeManifest(t, filepath.Join(first, "steamapps"), "999023", readFixture(t, "appmanifest_no_name.acf"))
	writeManifest(t, filepath.Join(second, "steamapps"), "999023", "Complete", 4, 1)

	d := Discover(first)
	if len(d.Apps) != 1 || d.Apps[0].LibraryPath != second || !d.Apps[0].Installed() {
		t.Errorf("Apps = %+v, want the complete copy from the second library", d.Apps)
	}
}

// The agent may read while Steam writes: a manifest cut off at ANY byte is
// either refused or complete, never a record with a wrong value.
func TestHalfWrittenManifestNeverYieldsAWrongRecord(t *testing.T) {
	for _, name := range []string{"appmanifest_new_download.acf", "appmanifest_no_name.acf"} {
		full := readFixture(t, name)
		want, _, err := parseManifest(full, fakeLibrary)
		if err != nil {
			t.Fatal(err)
		}
		closing := strings.LastIndex(full, "}")
		for cut := 0; cut < len(full); cut++ {
			got, _, err := parseManifest(full[:cut], fakeLibrary)
			if cut <= closing {
				if !isParseError(err) {
					t.Fatalf("%s cut at byte %d: got %+v, err %v, want a ParseError", name, cut, got, err)
				}
			} else if err != nil || !reflect.DeepEqual(got, want) {
				t.Fatalf("%s cut at byte %d: got %+v, err %v, want the full record", name, cut, got, err)
			}
		}
	}
}

func TestDiscoverSkipsDamagedManifestsForAppStatesToo(t *testing.T) {
	lib := t.TempDir()
	steamapps := filepath.Join(lib, "steamapps")
	writeLibraryFolders(t, steamapps, lib, nil)
	writeManifest(t, steamapps, "999001", "Installed", 4, 1)
	unnamed := readFixture(t, "appmanifest_no_name.acf")
	damaged := map[string]string{
		"999031": "",
		"999032": strings.Repeat("\x00", 512),
		"999033": unnamed[:len(unnamed)/2],
		"999034": strings.Replace(unnamed, "1026", "", 1),
		"999035": strings.Replace(unnamed, `"StateFlags"`, `"Other"`, 1),
		"999036": strings.Replace(unnamed, "1026", hugeDigitString, 1),
		"999037": strings.Replace(unnamed, "999023", "99x", 1),
	}
	for appid, content := range damaged {
		placeManifest(t, steamapps, appid, content)
	}

	d := Discover(lib)
	if len(d.Apps) != 1 || d.Apps[0].AppID != "999001" || len(d.Unnamed) != 0 {
		t.Errorf("Apps = %+v, Unnamed = %+v, want only 999001", d.Apps, d.Unnamed)
	}
	for appid := range damaged {
		if !anyWarningContains(d.Warnings, "appmanifest_"+appid+".acf") {
			t.Errorf("no warning for damaged manifest %s: %v", appid, d.Warnings)
		}
	}
	var parseErr *ParseError
	if _, _, err := parseManifest("", fakeLibrary); !errors.As(err, &parseErr) {
		t.Errorf("empty manifest: err = %v, want a ParseError", err)
	}
}

// The first copy still decides Apps; a plainly installed later copy is only
// noted on it.
func TestDiscoverNotesACompleteCopyInAnotherLibrary(t *testing.T) {
	cases := []struct {
		name          string
		first, second int
		want          bool
	}{
		{"unfinished first", 1026, 4, true},
		{"complete first", 4, 1026, false},
		{"second has an update pending", 1026, 6, false},
		{"both complete", 4, 4, false},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			tmp := t.TempDir()
			first, second := filepath.Join(tmp, "first"), filepath.Join(tmp, "second")
			writeLibraryFolders(t, filepath.Join(first, "steamapps"), first, []string{second})
			writeManifest(t, filepath.Join(first, "steamapps"), "999001", "Other", 1026, 1)
			writeManifest(t, filepath.Join(first, "steamapps"), "999025", "Twice", c.first, 1)
			writeManifest(t, filepath.Join(second, "steamapps"), "999025", "Twice", c.second, 1)

			d := Discover(first)
			if len(d.Apps) != 2 || d.Apps[0].CompleteElsewhere {
				t.Fatalf("Apps = %+v, want two, the first unmarked", d.Apps)
			}
			if a := d.Apps[1]; a.LibraryPath != first || a.StateFlags != c.first || a.CompleteElsewhere != c.want {
				t.Errorf("app = %+v, want the first copy with CompleteElsewhere = %v", a, c.want)
			}
		})
	}
}
