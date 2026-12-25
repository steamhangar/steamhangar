package client

import (
	"context"
	"encoding/json"
	"net/http"
	"reflect"
	"strings"
	"testing"

	"github.com/Riviera822/steamhangar/agent/report"
)

// WP FINISH-AGENT-1 (ADR-0032): one resend without app_states, for a server
// that refuses exactly this field.

const appStatesUnknown = `{"type":"extra_forbidden","loc":["body","app_states"],"msg":"Extra inputs are not permitted","input":[{"appid":480,"state_flags":1026}]}`

func appStatesPayload() report.Payload {
	p := presencePayload().WithLocalAddrs([]string{"192.168.1.5"})
	total := 123456789
	p.AppStates = []report.AppState{{AppID: 480, StateFlags: 1026, BytesTotal: &total}}
	return p
}

func bodyOf(t *testing.T, p report.Payload) string {
	t.Helper()
	b, err := json.Marshal(p)
	if err != nil {
		t.Fatal(err)
	}
	return string(b)
}

func TestReportInstalled_ResendsOnceWithoutAppStates(t *testing.T) {
	var rs recordingServer
	srv := rs.start(t, forbidExtras("client_id", "appids", "agent_version", "report_interval_seconds", "local_addrs"))

	payload := appStatesPayload()
	// No retries: the resend is not part of the retry budget.
	result, err := New(srv.URL, "k", testBackoff(), WithMaxRetries(0)).ReportInstalled(context.Background(), payload)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if !result.AppStatesDropped || result.Received != 2 {
		t.Errorf("result = %+v, want the accepted report with AppStatesDropped", result)
	}
	without := payload
	without.AppStates = nil
	if got, want := rs.got(), []string{bodyOf(t, payload), bodyOf(t, without)}; !reflect.DeepEqual(got, want) {
		t.Errorf("bodies = %q\nwant     %q", got, want)
	}
	if len(payload.AppStates) != 1 {
		t.Error("the caller's payload was changed")
	}
}

func TestReportInstalled_KnownAppStatesAreNotResent(t *testing.T) {
	var rs recordingServer
	srv := rs.start(t, func([]byte) (int, string) { return http.StatusOK, okBody })

	result, err := New(srv.URL, "k", testBackoff()).ReportInstalled(context.Background(), appStatesPayload())
	if err != nil || result.AppStatesDropped {
		t.Fatalf("result = %+v, err = %v, want a plain success", result, err)
	}
	if n := len(rs.got()); n != 1 {
		t.Errorf("server saw %d request(s), want 1", n)
	}
}

// A server that keeps refusing gets two requests, not a loop.
func TestReportInstalled_AppStatesResendHappensOnlyOnce(t *testing.T) {
	var rs recordingServer
	srv := rs.start(t, func([]byte) (int, string) {
		return http.StatusUnprocessableEntity, `{"detail":[` + appStatesUnknown + `]}`
	})

	_, err := New(srv.URL, "k", testBackoff()).ReportInstalled(context.Background(), appStatesPayload())
	if err == nil {
		t.Fatal("want an error")
	}
	if n := len(rs.got()); n != 2 {
		t.Errorf("server saw %d request(s), want exactly 2", n)
	}
}

// A transient failure of the resend is retried like any other, still
// without app_states.
func TestReportInstalled_RetriesAfterTheResendStayWithoutAppStates(t *testing.T) {
	var rs recordingServer
	n := 0 // requests are sequential
	srv := rs.start(t, func(body []byte) (int, string) {
		n++
		switch {
		case strings.Contains(string(body), "app_states"):
			return http.StatusUnprocessableEntity, `{"detail":[` + appStatesUnknown + `]}`
		case n == 2:
			return http.StatusServiceUnavailable, `{}`
		}
		return http.StatusOK, okBody
	})

	result, err := New(srv.URL, "k", testBackoff()).ReportInstalled(context.Background(), appStatesPayload())
	if err != nil || !result.AppStatesDropped {
		t.Fatalf("result = %+v, err = %v, want success without app_states", result, err)
	}
	bodies := rs.got()
	if len(bodies) != 3 || strings.Contains(bodies[1]+bodies[2], "app_states") {
		t.Errorf("bodies = %q, want 3 with app_states only in the first", bodies)
	}
}

func TestReportInstalled_NoResendForAnyOtherRefusal(t *testing.T) {
	entry := func(typ, loc string) string { return `{"type":"` + typ + `","loc":` + loc + `,"msg":"x"}` }
	list := func(entries ...string) string { return `{"detail":[` + strings.Join(entries, ",") + `]}` }
	cases := []struct {
		name string
		code int
		body string
	}{
		{"another error after it", 422, list(appStatesUnknown, entry("value_error", `["body","client_id"]`))},
		{"another error before it", 422, list(entry("value_error", `["body","client_id"]`), appStatesUnknown)},
		{"another unknown field too", 422, list(appStatesUnknown, entry("extra_forbidden", `["body","local_addrs"]`))},
		{"only another unknown field", 422, list(entry("extra_forbidden", `["body","local_addrs"]`))},
		{"a value inside the field", 422, list(entry("less_than_equal", `["body","app_states",0,"appid"]`))},
		{"an unknown key inside the field", 422, list(entry("extra_forbidden", `["body","app_states",0,"x"]`))},
		{"another error type for the field", 422, list(entry("too_long", `["body","app_states"]`))},
		{"not in the body", 422, list(entry("extra_forbidden", `["query","app_states"]`))},
		{"null entry", 422, list(appStatesUnknown, "null")},
		{"empty list", 422, list()},
		{"text detail", 422, `{"detail":"app_states"}`},
		{"no JSON", 422, `<html>app_states</html>`},
		{"same body with 400", 400, list(appStatesUnknown)},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			var rs recordingServer
			srv := rs.start(t, func([]byte) (int, string) { return c.code, c.body })
			_, err := New(srv.URL, "k", testBackoff()).ReportInstalled(context.Background(), appStatesPayload())
			if err == nil {
				t.Fatal("want an error")
			}
			if n := len(rs.got()); n != 1 {
				t.Errorf("server saw %d request(s), want 1 (no resend)", n)
			}
		})
	}
}

// A report that carried no app_states is never resent for it.
func TestReportInstalled_NoResendWhenTheFieldWasNotSent(t *testing.T) {
	var rs recordingServer
	srv := rs.start(t, func([]byte) (int, string) {
		return http.StatusUnprocessableEntity, `{"detail":[` + appStatesUnknown + `]}`
	})
	if _, err := New(srv.URL, "k", testBackoff()).ReportInstalled(context.Background(), presencePayload()); err == nil {
		t.Fatal("want an error")
	}
	if n := len(rs.got()); n != 1 {
		t.Errorf("server saw %d request(s), want 1", n)
	}
}

// An rc17..rc24 server that has a second objection is new enough: the error
// is the plain 422, not the advice to update to MinServerVersion.
func TestReportInstalled_AppStatesRefusalNeverAdvisesTheMinimumVersion(t *testing.T) {
	var rs recordingServer
	srv := rs.start(t, func([]byte) (int, string) {
		return http.StatusUnprocessableEntity,
			`{"detail":[{"type":"value_error","loc":["body","client_id"],"msg":"bad client"},` + appStatesUnknown + `]}`
	})
	_, err := New(srv.URL, "k", testBackoff()).ReportInstalled(context.Background(), appStatesPayload())
	if err == nil {
		t.Fatal("want an error")
	}
	if msg := err.Error(); strings.Contains(msg, "update vault-api") ||
		!strings.HasPrefix(msg, "server returned HTTP 422: ") || !strings.Contains(msg, "bad client") {
		t.Errorf("err = %q, want the plain 422 text", msg)
	}
}
