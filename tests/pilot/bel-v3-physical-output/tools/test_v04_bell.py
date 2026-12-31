"""Local signal/implementation guard tests; not Android playback or acoustic evidence."""
import array, math, pathlib, sys, unittest, wave
ROOT = pathlib.Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/id/min4/bellphysicalpilot"
class BellAsset(unittest.TestCase):
    def setUp(self):
        with wave.open(str(ROOT / "app/src/main/res/raw/min4_test_bell.wav"),"rb") as f:
            self.rate=f.getframerate()
            self.params=(f.getnchannels(),f.getsampwidth(),self.rate,f.getnframes(),f.getcomptype())
            self.a=array.array("h",f.readframes(f.getnframes()))
            if sys.byteorder!="little": self.a.byteswap()
    def test_pcm_shape(self):
        self.assertEqual(self.params,(1,2,16000,28800,"NONE"))
    def test_no_clipping(self):
        self.assertTrue(14000 < max(map(abs,self.a)) < 22000)
    def test_two_pulses_and_gap(self):
        def rms(lo,hi):
            xs=self.a[int(lo*self.rate):int(hi*self.rate)]
            return math.sqrt(sum(x*x for x in xs)/len(xs))
        self.assertGreater(rms(.12,.56),8000)
        self.assertEqual(rms(.72,.88),0)
        self.assertGreater(rms(1.02,1.46),8000)
    def test_bounded_soft_edges(self):
        self.assertEqual(self.a[0],0)
        self.assertEqual(self.a[-1],0)
        self.assertLess(max(map(abs,self.a[:20])),2000)
    def test_api_completion_and_no_volume_override(self):
        s=(JAVA/"NativeAudioDriver.java").read_text()
        self.assertIn("R.raw.min4_test_bell",s)
        self.assertIn("player.setOnCompletionListener",s)
        self.assertIn('log(g,"ANDROID_TONE_MEDIA_COMPLETED");done.run()',s)
        self.assertNotIn("ToneGenerator",s)
        self.assertNotIn("setStreamVolume",s)
        self.assertNotIn("setVolume",s)
    def test_single_physical_alarm_method(self):
        s=(JAVA/"UnifiedScheduler.java").read_text()
        self.assertEqual(s.count("m.setAlarmClock("),1)
        self.assertIn('}else m.setExactAndAllowWhileIdle(',s)
        self.assertIn("PendingIntent.FLAG_IMMUTABLE",s)
        self.assertIn("m.cancel(pi);pi.cancel()",s)
if __name__=="__main__": unittest.main(verbosity=2)
