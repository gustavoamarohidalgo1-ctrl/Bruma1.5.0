import math
import unittest
from audio_metrics import RATE, signal, measure, coverage, compare
from verificar_apk import native_calls
from salida_pcm import packet_phases
from revisar_pruebas import check_bar, check_intervals


class Metrics(unittest.TestCase):
    tone = [.1*math.sin(n * 537 * math.tau / RATE) for n in range(1024)]

    def test_packet_times_not_decoded_offsets_determine_stage_and_channel_counts(self):
        events = {'play': .75, 'pause': 4}
        summary = packet_phases([.7,.73,3.95,4.02], [2,4,2,2], [0,1,0,-3,1,0,0,0,0,-2], events, .02)
        rows = summary['stages']
        self.assertEqual(['before','play','pause'], [r['stage'] for r in rows])
        self.assertEqual([1,2,1], [r['nonzero_samples'] for r in rows])
        self.assertEqual([1,3,1], [r['samples_per_channel'] for r in rows])
        self.assertEqual([1,3,2], [r['peak_int'] for r in rows])
        self.assertEqual(.75, rows[1]['first_packet_s'])
        self.assertEqual(3.97, rows[1]['last_packet_s'])

    def test_incomplete_phases_or_unsynchronized_clocks_are_rejected(self):
        args = [[0,1], [2,2], [0,0,0,0], {'play':.75}, .01]
        for pos,bad in [(0,[1,0]), (0,[.25,.3]), (0,[0,math.nan]), (1,[1,3]), (1,[4]),
                        (2,[0,0]), (3,{}), (3,{'a':2,'b':1}), (4,-.01), (4,.3)]:
            sample = args[:]
            sample[pos] = bad
            self.assertRaises(ValueError, packet_phases, *sample)

    def test_toolbar_rejects_extra_controls_overlap_and_unused_space(self):
        bar = dict(viewport=864, fields=3, old_audio_target=False, address_width=606,
                   shield=[25,68,129,176], editor=[129,68,735,176], reload=[735,68,834,176])
        check_bar(bar)
        previous = dict(bar, fields=4, old_audio_target=True, address_width=507,
                        editor=[129,68,636,176], reload=[636,68,735,176])
        check_bar(previous, previous=True)
        for invalid in [previous, dict(bar, fields=4), dict(bar, old_audio_target=True),
                        dict(bar, reload=[730,68,834,176]), dict(bar, address_width=507),
                        dict(previous, fields=3, old_audio_target=False)]:
            self.assertRaises(ValueError, check_bar, invalid)

    def test_includes_first_and_last_frame_and_partial_recordings(self):
        for values in (self.tone, self.tone[:500], [0]*1024+self.tone, self.tone+[0]*1041,
                       [0]*1025+self.tone, [0]*1100+self.tone[:600]):
            self.assertGreater(signal(values,537), -26)
        self.assertEqual(signal([0]*128,537), -180)
        self.assertRaises(ValueError, signal, [], 537)

    def test_stereo_cancellation_is_not_silence(self):
        actual = measure([self.tone, [-x for x in self.tone]], [537])
        self.assertGreater(actual["signal_dbfs"]["537"], -21)
        self.assertFalse(actual["all_samples_zero"])

    def test_endurance_rejects_stale_counters_pauses_and_hidden_playback(self):
        def example():
            parts = [dict(player=['running',1,1,1,True,True,'visible',True,0,0,0,100*(i+1),True],
                          observations=20,advances=[17,19,17],max_playback_s=[3,6,3],elapsed_s=5+i*8)
                     for i in range(9)]
            return dict(intervals=parts,events_s={'tap':1,'verified':69},observations=180,
                        player=parts[-1]['player'],max_playback_s=[3,6,3])
        check_intervals(example())
        for index,value in [(6,'hidden'),(11,400),(4,False),(0,'suspended')]:
            sample=example()
            sample['intervals'][4]['player'][index]=value
            self.assertRaises(ValueError,check_intervals,sample)
        for field,value in [('elapsed_s',5),('advances',[11,0,18]),('max_playback_s',[0,6,2])]:
            sample=example()
            sample['intervals'][4][field]=value
            self.assertRaises(ValueError,check_intervals,sample)

    def test_reject_transients_missing_controls_and_noisy_channels(self):
        control = dict(**measure([self.tone],[537]),sparse=False)
        muted = dict(**measure([[0]*1024],[537]),sparse=False)
        control["signal_dbfs"] = {str(f):-40 for f in (537,730,953,1191)}
        muted["signal_dbfs"] = {str(f):-170 for f in (537,730,953,1191)}
        compare(dict(normal=muted, control=control))
        self.assertRaises(ValueError,compare,dict(normal=muted))
        self.assertRaises(ValueError,compare,dict(control=muted,normal=muted))
        for key, value in (("peak_dbfs",-30),("sparse",True),("signal_dbfs",{**muted["signal_dbfs"],"537": -65}),
                           ("signal_dbfs",{}),("peak_dbfs",float("nan"))):
            altered = muted.copy()
            altered[key] = value
            self.assertRaises(ValueError,compare,dict(control=control,normal=altered))

    def test_separate_reference_for_each_audio_path(self):
        base = dict(**measure([[0]*1024],[1681]),sparse=False)
        ref = {**base,"signal_dbfs":{"1681":-50}}
        compare(dict(rtcControl=ref,rtc=base))
        self.assertRaises(ValueError,compare,dict(directControl=ref,rtc=base))
        self.assertRaises(ValueError,compare,dict(control=ref,nativeOnly=base))
        self.assertRaises(ValueError,compare,{})

    def test_startup_must_have_its_own_autoplay_control(self):
        freqs = (537,730,953,1191)
        quiet = dict(**measure([[0]*1024,[0]*1024],freqs),sparse=False)
        active = {**quiet,'signal_dbfs':{str(f):-42 for f in freqs},'peak_dbfs':-34}
        compare(dict(arrivalControl=active,releaseArrival=quiet))
        self.assertRaises(ValueError,compare,dict(stressControl=active,releaseArrival=quiet))
        for f in freqs:
            detected = {**quiet,'signal_dbfs':{**quiet['signal_dbfs'],str(f):-73}}
            self.assertRaises(ValueError,compare,dict(arrivalControl=active,releaseArrival=detected))

    def test_incomplete_or_disordered_clock(self):
        times = [x/50 for x in range(400)]
        events = dict(play=3)
        self.assertTrue(coverage(times,int(8*RATE*.94),8,events)["sparse"])
        self.assertTrue(coverage(times[:40]+times[50:],8*RATE,8,events)["sparse"])
        self.assertRaises(ValueError,coverage,times[::-1],8*RATE,8,events)
        self.assertRaises(ValueError,coverage,times,8*RATE,8,dict(play=float("nan")))

    def test_rejects_single_sample_click_even_without_a_matching_tone(self):
        freqs = (537,730,953,1191)
        silent = [0]*4096
        click = silent.copy()
        click[2047] = .002
        trace = dict(**measure([silent,click],freqs),sparse=False)
        self.assertLess(max(trace['signal_dbfs'].values()),-75)
        reference = {**trace,'signal_dbfs':{str(f):-40 for f in freqs}}
        self.assertRaises(ValueError,compare,dict(control=reference,normal=trace))

    def test_compiled_flag_requires_true_in_the_correct_register(self):
        register = 'const/4 v3, #int 1'
        call = ('invoke-interface {v2, v3}, Lorg/chromium/support_lib_boundary/'
                'WebViewProviderBoundaryInterface;.setAudioMuted:(Z)V')
        query = 'invoke-interface {v2}, Lorg/chromium/support_lib_boundary/WebViewProviderBoundaryInterface;.isAudioMuted:()Z'
        self.assertEqual(native_calls([register,call,query])['writes'],1)
        for bad in ('const/4 v3, #int 0','const/4 v2, #int 1','const/4 v3, #int 10',''):
            self.assertRaises(ValueError,native_calls,[bad,call,query])
        self.assertRaises(ValueError,native_calls,[register,call])
        self.assertRaises(ValueError,native_calls,[register,call,register,call,query])

    def test_sparse_clock_and_interval(self):
        events = dict(play=2,back=5)
        times = [x/50 for x in range(400)]
        self.assertFalse(coverage(times,8*RATE,8,events)["sparse"])
        self.assertTrue(coverage(times,20480,8,events)["sparse"])
        self.assertTrue(coverage(times[:40]+times[100:],8*RATE,8,events)["sparse"])
        self.assertRaises(ValueError,coverage,times,8*RATE,8,dict(play=3,back=9))


if __name__ == '__main__':
    unittest.main()
