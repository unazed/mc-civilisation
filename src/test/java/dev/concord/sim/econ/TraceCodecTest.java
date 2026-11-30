package dev.concord.sim.econ;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TraceCodecTest {
    @Test
    void everyRecordRoundTripsExactly() {
        for (Trace t : Samples.all()) {
            String line = TraceCodec.line(t);
            Trace back = TraceCodec.read(line);
            assertEquals(t.getClass(), back.getClass());
            assertEquals(line, TraceCodec.line(back));
        }
    }

    @Test
    void doublesKeepEveryBit() {
        double awkward = 0.1 + 0.2;
        Trace t = new Trace.HungerStep(1, "s", "v", 0, 0, 0, 0, 0, awkward, Math.ulp(1.0), -0.0, 1e-300);
        Trace.HungerStep back = (Trace.HungerStep) TraceCodec.read(TraceCodec.line(t));
        assertEquals(Double.doubleToRawLongBits(awkward), Double.doubleToRawLongBits(back.hunger()));
        assertEquals(Double.doubleToRawLongBits(Math.ulp(1.0)), Double.doubleToRawLongBits(back.accrued()));
        assertEquals(Double.doubleToRawLongBits(1e-300), Double.doubleToRawLongBits(back.accruedAfter()));
    }

    @Test
    void bigLongsSurvive() {
        Trace.Harvest h = (Trace.Harvest) Samples.all().get(5);
        assertEquals(h.farm(), ((Trace.Harvest) TraceCodec.read(TraceCodec.line(h))).farm());
    }
}
