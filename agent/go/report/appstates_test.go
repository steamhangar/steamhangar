package report

import (
	"reflect"
	"strconv"
	"testing"

	"github.com/Riviera822/steamhangar/agent/acf"
)

// WP FINISH-AGENT-1 (ADR-0032): app_states. Invented apps only.

func stateApp(appid string, flags int, bytes ...int) acf.InstalledApp {
	app := installedApp(appid, "G"+appid, flags)
	if len(bytes) == 1 {
		app.BytesToDownload = &bytes[0]
	}
	return app
}

func buildWithStates(t *testing.T, apps, unnamed []acf.InstalledApp) (Payload, []string) {
	t.Helper()
	p, err := BuildReport(apps, "pc")
	if err != nil {
		t.Fatal(err)
	}
	return p.WithAppStates(apps, unnamed)
}

func TestWithAppStates_OneEntryPerAppThatIsNotPlainlyInstalled(t *testing.T) {
	p, notes := buildWithStates(t, []acf.InstalledApp{
		stateApp("40", 1030, 250),
		stateApp("10", 4, 99),
		stateApp("30", 1026, 7000),
		stateApp("20", 6),
		stateApp("50", 0),
	}, nil)
	want := `{"client_id":"pc","appids":[10,20,40],"app_states":[` +
		`{"appid":20,"state_flags":6},` +
		`{"appid":30,"state_flags":1026,"bytes_total":7000},` +
		`{"appid":40,"state_flags":1030,"bytes_total":250},` +
		`{"appid":50,"state_flags":0}]}`
	if got := marshal(t, p); got != want {
		t.Errorf("payload = %s\nwant      %s", got, want)
	}
	if len(notes) != 0 {
		t.Errorf("notes = %q, want none", notes)
	}
}

func TestWithAppStates_LeftOutWhenEveryAppIsPlainlyInstalled(t *testing.T) {
	apps := []acf.InstalledApp{stateApp("20", 4), stateApp("10", 4, 5)}
	p, notes := buildWithStates(t, apps, []acf.InstalledApp{stateApp("30", 4)})
	if got, want := marshal(t, p), `{"client_id":"pc","appids":[10,20]}`; got != want {
		t.Errorf("payload = %s, want %s", got, want)
	}
	if len(notes) != 0 {
		t.Errorf("notes = %q, want none", notes)
	}
}

func TestWithAppStates_UnnamedManifest(t *testing.T) {
	p, _ := buildWithStates(t,
		[]acf.InstalledApp{stateApp("10", 4), stateApp("20", 1030, 5)},
		[]acf.InstalledApp{
			stateApp("10", 1026, 1), // complete in another library
			stateApp("20", 1026, 2), // named manifest wins
			stateApp("30", 1026, 3),
			stateApp("30", 2, 4), // first one wins
			stateApp("40", 6),    // never counts as installed
		})
	want := `{"client_id":"pc","appids":[10,20],"app_states":[` +
		`{"appid":20,"state_flags":1030,"bytes_total":5},` +
		`{"appid":30,"state_flags":1026,"bytes_total":3},` +
		`{"appid":40,"state_flags":6}]}`
	if got := marshal(t, p); got != want {
		t.Errorf("payload = %s\nwant      %s", got, want)
	}
}

func TestWithAppStates_ValueLimits(t *testing.T) {
	const maxUint32 = 4294967295
	const maxBytes = 1000000000000000
	n := func(v int) *int { return &v }
	cases := []struct {
		name string
		app  acf.InstalledApp
		want []AppState // nil: dropped
	}{
		{"appid 0", stateApp("0", 1026), nil},
		{"appid 1", stateApp("1", 1026), []AppState{{AppID: 1, StateFlags: 1026}}},
		{"appid max", stateApp("4294967295", 1026), []AppState{{AppID: maxUint32, StateFlags: 1026}}},
		{"appid above max", stateApp("4294967296", 1026), nil},
		{"flags 0", stateApp("7", 0), []AppState{{AppID: 7}}},
		{"flags max", stateApp("7", maxUint32), []AppState{{AppID: 7, StateFlags: maxUint32}}},
		{"flags above max", stateApp("7", maxUint32+1), nil},
		{"bytes 0", stateApp("7", 2, 0), []AppState{{AppID: 7, StateFlags: 2}}},
		{"bytes 1", stateApp("7", 2, 1), []AppState{{AppID: 7, StateFlags: 2, BytesTotal: n(1)}}},
		{"bytes max", stateApp("7", 2, maxBytes), []AppState{{AppID: 7, StateFlags: 2, BytesTotal: n(maxBytes)}}},
		{"bytes above max", stateApp("7", 2, maxBytes+1), []AppState{{AppID: 7, StateFlags: 2}}},
	}
	for _, c := range cases {
		p, notes := basePayload().WithAppStates([]acf.InstalledApp{c.app}, nil)
		if !reflect.DeepEqual(p.AppStates, c.want) {
			t.Errorf("%s: AppStates = %+v, want %+v", c.name, p.AppStates, c.want)
		}
		if (len(notes) == 1) != (c.want == nil) {
			t.Errorf("%s: notes = %q, want one note exactly for a dropped entry", c.name, notes)
		}
	}
}

// Above 500 entries the lowest app ids stay, whatever the input order.
func TestWithAppStates_KeepsTheLowest500(t *testing.T) {
	var apps []acf.InstalledApp
	for id := 501; id >= 1; id-- {
		apps = append(apps, stateApp(strconv.Itoa(id), 1026))
	}
	p, notes := basePayload().WithAppStates(apps[1:], nil) // 1..500
	if len(p.AppStates) != 500 || len(notes) != 0 {
		t.Fatalf("500 apps: %d entries, notes %q, want all and no note", len(p.AppStates), notes)
	}
	p, notes = basePayload().WithAppStates(apps, nil)
	if len(p.AppStates) != 500 || p.AppStates[0].AppID != 1 || p.AppStates[499].AppID != 500 {
		t.Errorf("501 apps: %d entries, want exactly the ids 1..500", len(p.AppStates))
	}
	if len(notes) != 1 {
		t.Errorf("notes = %q, want one", notes)
	}
}
