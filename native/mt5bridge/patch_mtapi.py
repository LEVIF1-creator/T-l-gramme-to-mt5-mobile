#!/usr/bin/env python3
"""Fail-closed patch for the pinned mtapi source. No network or credentials.
Reject a source revision that does not match the reviewed anchors.
"""
import pathlib
import sys

root = pathlib.Path(sys.argv[1])
trade = root / "trade.go"
types = root / "types.go"

def replace_once(text, old, new):
    if text.count(old) != 1:
        raise RuntimeError("Unexpected upstream source: " + old[:80])
    return text.replace(old, new, 1)

s = trade.read_text()
t = types.read_text()

# Do not retry on requotes or try the other execution mode. A fresh
# Telegram instruction and a new explicit decision are required.
start = s.index("func (c *Client) runMarketTrade(")
end = s.index("// tradeWithRequoteRetry", start)
s = s[:start] + """func (c *Client) runMarketTrade(ctx context.Context, symbol string, build func(action uint32, price float64) wire.OpParams, priceFor func() (float64, bool)) (TradeResult, error) {
    if c.cfg.Execution != ExecutionMarket && c.cfg.Execution != ExecutionInstant {
        return TradeResult{}, errors.New("explicit execution mode required")
    }
    if err := ctx.Err(); err != nil { return TradeResult{}, err }
    action, _ := c.marketAction(symbol)
    price, ok := priceFor()
    if !ok { return TradeResult{}, ErrNoQuote }
    return c.doTrade(ctx, build(action, price))
}

""" + s[end:]

# Match the action identifier in the echoed Op record, not just
# whichever trade event was received next. Bare responses cannot
# establish a ticket or a verified execution outcome.
t = replace_once(t, "type TradeEvent struct {\n", "type TradeEvent struct {\n\tActionID uint32\n")
s = replace_once(s, "ev := TradeEvent{\n", "ev := TradeEvent{\n\t\tActionID: binary.LittleEndian.Uint32(body[4:8]),\n")
s = replace_once(s, "func (c *Client) sendTrade(ctx context.Context, op []byte) (TradeResult, error) {\n", """func (c *Client) sendTrade(ctx context.Context, op []byte) (TradeResult, error) {
    if len(op) != wire.OpSize { return TradeResult{}, errors.New("invalid trade record") }
    expectedAction := binary.LittleEndian.Uint32(op[:4])
    if expectedAction == 0 { return TradeResult{}, errors.New("invalid trade action ID") }
    if err := ctx.Err(); err != nil { return TradeResult{}, err }
""")
s = replace_once(s, "\tif err := c.sendEncryptedOn(sess, wire.CmdTrade, op); err != nil {", "\tif err := ctx.Err(); err != nil { return TradeResult{}, err }\n\tif err := c.sendEncryptedOn(sess, wire.CmdTrade, op); err != nil {")
s = replace_once(s, "if ev.Retcode != 10002 {", "if matchingFinalTradeEvent(expectedAction, ev) {")
s = replace_once(s, "\tstart := time.Now()\n\tdeadline := time.NewTimer(tradeTimeout)\n\tdefer deadline.Stop()\n\tfallback := time.NewTimer(tradeFallbackDelay)\n\tdefer fallback.Stop()\n\tvar cmd12Resp *wire.Response", "\tdeadline := time.NewTimer(tradeTimeout)\n\tdefer deadline.Stop()")
s = replace_once(s, """		case resp := <-ch:
			cmd12Resp = resp
			if time.Since(start) > tradeFallbackDelay {
				return tradeResultFromCmd12(resp), nil
			}
		case <-fallback.C:
			if cmd12Resp != nil {
				return tradeResultFromCmd12(cmd12Resp), nil
			}""", """		case <-ch:
            // Uncorrelated reply: wait for a matching detailed event.
            // If absent, report an uncertain submission at timeout.
""")
s += """
func matchingFinalTradeEvent(expected uint32, ev TradeEvent) bool {
    return expected != 0 && ev.ActionID == expected && ev.Retcode != 10002
}
"""
# The broker's explicit filling mode must reach both opening and closing.
s = replace_once(s, "type TradeOptions struct {\n", "type TradeOptions struct {\n\tFillingIOC bool // explicitly configured by the account owner\n")
s = replace_once(s, "filling := uint32(wire.FillFOK)\n", "filling := uint32(wire.FillFOK)\n\tif opts.FillingIOC { filling = uint32(wire.FillIOC) }\n")
s = replace_once(s, "\t\t\tTypeFilling:    wire.FillFOK,", "\t\t\tTypeFilling:    rikoFilling(opts),")
s += """
func rikoFilling(opts TradeOptions) uint32 {
    if opts.FillingIOC { return wire.FillIOC }
    return wire.FillFOK
}
"""
trade.write_text(s)
types.write_text(t)
(root / "riko_transport_test.go").write_text("""package mtapi
import "testing"
func TestRikoMatchingFinalEvent(t *testing.T) {
    cases := []struct{ expected, actual uint32; code int; want bool }{
        {42,42,10009,true},
        {42,43,10009,false},
        {42,42,10002,false},
        {0,0,10009,false},
        {42,0,10009,false},
        {42,42,10013,true},
    }
    for _,c := range cases {
        if matchingFinalTradeEvent(c.expected,TradeEvent{ActionID:c.actual,Retcode:c.code}) != c.want { t.Fatalf("unexpected match: %+v",c) }
    }
}
""")
print("RIKO: one-shot trade transport patch applied; action-ID correlation required")
