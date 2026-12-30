"""Regresiones del verificador con copias efímeras de mediciones de 1.5.0."""
from copy import deepcopy
import unittest
from unittest.mock import patch

import revisar_pruebas as review


class EvidenceChecks(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.apk = review.read('apk.json')
        cls.android = review.read('android-15.json')

    def test_each_system_requires_its_own_api_level_and_architecture(self):
        for number, api, name in ((11,30,'11-actualizado'),(15,35,'15'),(16,36,'16'),(17,37,'17')):
            record = review.read('android-'+name+'.json')
            self.assertEqual(record['api'], api)
            review.check_platform(record, number)
            for field, value in (('api',api+1),('android',number+1),('abi','x86_64')):
                with self.subTest(system=number,field=field), self.assertRaises(ValueError):
                    review.check_platform({**record,field:value},number)

    def test_provider_update_requires_same_install_and_both_profiles(self):
        old = review.read('android-11.json')
        trial = review.read('android-11-actualizado.json')
        review.check_updated_provider(old,trial,self.apk)
        for key, value in [('provider',old['provider']),('install_stamps_sha256','otro'),('sha256','otro')]:
            with self.subTest(key=key), self.assertRaises(ValueError):
                review.check_updated_provider(old,{**trial,key:value},self.apk)
        for mode,field,value in [('normal','document_loads',2),('privada','secure',False),
                                ('privada','native','1 de 1'),('normal','results',['1 de 2']),
                                ('privada','page','0 de 1')]:
            changed = deepcopy(trial)
            changed[mode][field] = value
            with self.subTest(field=field), self.assertRaises(ValueError):
                review.check_updated_provider(old,changed,self.apk)

    def test_blocks_unconfirmed_erase_and_late_network_request(self):
        review.check_routes_and_storage(15, self.android)
        for field, value in [('accepted', False), ('resumed', False), ('navigation_requests', 1),
                             ('control_request_status', 404), ('removed', False)]:
            data = deepcopy(self.android)
            data['process_cuts'][-1][field] = value
            with self.subTest(field=field), self.assertRaises(ValueError):
                review.check_routes_and_storage(15, data)

    def test_missing_audio_does_not_count_as_silence_on_caption_selection(self):
        review.check_caption_retries(self.android, self.apk)
        self.assertTrue(self.android['additional_attempts'])
        for fault in ('duplicate','profile','coverage','tone','duration'):
            changed = deepcopy(self.android)
            rejected = changed['additional_attempts'][0]
            sample = rejected['trial']['pcm']
            if fault == 'duplicate':
                changed['additional_attempts'].append(deepcopy(rejected))
            elif fault == 'profile':
                rejected['trial']['private'] = not rejected['trial']['private']
            elif fault == 'coverage':
                sample['sparse'] = False
            elif fault == 'tone':
                sample['signal_dbfs']['730'] = -52
            else:
                sample['requested_seconds'] = 14
            with self.subTest(fault=fault), self.assertRaises(ValueError):
                review.check_caption_retries(changed,self.apk)

    def test_caption_requires_explicit_single_download_and_advancing_video(self):
        review.check_optimized_captions(self.android, self.apk)
        for field, value in [('advance_seconds', .1), ('track_requests', {'/es.vtt': 1, '/en.vtt': 1}),
                             ('private', False), ('sha256', 'otro')]:
            data = deepcopy(self.android)
            data['optimized_captions']['privada'][field] = value
            with self.subTest(field=field), self.assertRaises(ValueError):
                review.check_optimized_captions(data, self.apk)

    def test_silent_but_incomplete_samples_are_not_a_pass(self):
        data = deepcopy(self.android)
        sample = data['optimized_captions']['normal']['pcm']
        sample['max_packet_gap_s'] = 1
        with self.assertRaisesRegex(ValueError, 'Muestreo'):
            review.check_optimized_captions(data, self.apk)
        sample['max_packet_gap_s'] = .01
        sample['peak_int'] = 80
        with self.assertRaisesRegex(ValueError, 'PCM'):
            review.check_optimized_captions(data, self.apk)

    def test_repeat_readings_require_an_independent_player_without_the_browser(self):
        pairs = review.read('continuidad-15.json')
        review.check_rotation_comparison(self.android,self.apk,pairs)
        for fault in ('active','same','focus','portrait','order','short','paused','tone'):
            sample = deepcopy(pairs)
            first = sample[0][0]['trial']
            if fault == 'active':
                first['browser_closed'] = False
            elif fault == 'same':
                sample[1][-1]['trial'] = deepcopy(first)
            elif fault == 'focus':
                first['focus'].append('cambio=-2')
            elif fault == 'portrait':
                first['rotation'][1]['width'] = 1
            elif fault == 'order':
                sample[1].reverse()
            elif fault == 'paused':
                sample[1][1]['trial']['paused'][1] = False
            elif fault == 'tone':
                first['audio']['drops_3db'] += 10
            else:
                first['audio']['requested_seconds'] = 9
            with self.subTest(fault=fault), self.assertRaises(ValueError):
                review.check_rotation_comparison(self.android,self.apk,sample)

    def test_rejects_interruption_even_when_focus_is_reported_unchanged(self):
        data = review.read('convivencia-15.json')
        signal = data['focus']['normal']['audio']
        signal['rms_10ms_dbfs'][350:360] = [-100] * 10
        signal['rms_10ms_drops'] = sum(x < signal['rms_10ms_median'] - 3 for x in signal['rms_10ms_dbfs'])
        with patch.object(review, 'read', return_value=data), self.assertRaisesRegex(ValueError, 'Interrupción'):
            review.check_coexistence(15, self.apk)

    def test_external_audio_rejects_missing_or_relabelled_samples(self):
        original = review.read('convivencia-16.json')
        self.assertTrue(original['incomplete_focus'])
        with patch.object(review, 'read', return_value=original):
            review.check_coexistence(16, self.apk)
        for fault in ('accepted', 'duplicate', 'coverage', 'level', 'window', 'focus', 'volume'):
            data = deepcopy(original)
            item = data['incomplete_focus'][0]
            audio = item['audio']
            if fault == 'accepted':
                data['focus'][item['mode']] = data['incomplete_focus'].pop(0)
            elif fault == 'duplicate':
                data['incomplete_focus'].append(deepcopy(item))
            elif fault == 'coverage':
                audio['coverage_fraction'] = 1
            elif fault == 'level':
                audio['rms_10ms_median'] = -45
            elif fault == 'window':
                audio['reference_windows_dbfs'].pop()
            elif fault == 'focus':
                item['focus'].append('cambio=-2')
            elif fault == 'volume':
                item['volume_after'] = ['Muted: true']
            with self.subTest(fault=fault), patch.object(review, 'read', return_value=data), self.assertRaises(ValueError):
                review.check_coexistence(16, self.apk)

    def test_no_substitution_of_virtual_bluetooth_baseline(self):
        data = review.read('bluetooth-15.json')
        data['closed_handover']['browser_closed'] = False
        with patch.object(review, 'read', return_value=data), self.assertRaisesRegex(ValueError, 'detenido'):
            review.check_bluetooth(self.apk, 15)

    def test_continuous_requires_both_references_and_a_new_recording(self):
        android = review.read('android-17.json')
        source = review.read('continuo-17.json')
        for field in ('reference', 'repeats', 'same', 'closed', 'static', 'marks'):
            data = deepcopy(source)
            if field in ('reference', 'repeats'):
                data.pop(field)
            elif field == 'same':
                data['repeats'] = [deepcopy(data['accepted'])]
            elif field == 'marks':
                data['reference']['longStatic']['checks_s'].pop()
            else:
                data['reference']['longClosed' if field == 'closed' else 'longStatic']['static'] = field == 'closed'
            with self.subTest(field=field), patch.object(review, 'read', side_effect=[data, android]), self.assertRaises(ValueError):
                review.check_continuous(self.apk, 17)

    def test_vertical_report_cannot_stand_in_for_landscape(self):
        with self.assertRaisesRegex(ValueError, 'Interfaz'):
            review.check_interface(self.android['interface'], horizontal=True)

    def test_tablet_requires_both_widths_at_every_text_scale(self):
        review.check_tablet(self.android)
        for bad in ('phone', 'rotation', 'missing', 'text'):
            data = {'tablet': deepcopy(self.android['tablet'])}
            layouts = data['tablet']
            if bad == 'phone':
                layouts['portrait'] = self.android['interface']
            elif bad == 'rotation':
                layouts['landscape'] = layouts['portrait']
            elif bad == 'missing':
                del layouts['portrait']
            else:
                layouts['landscape']['maxima'][0]['scale'] = '1.5'
            with self.subTest(fault=bad), self.assertRaises(ValueError):
                review.check_tablet(data)

    def test_rotation_must_keep_protection_across_three_orientations(self):
        device = review.read('android-16.json')
        review.check_rotation(device, self.apk)
        for index, field, value in [(1, 'secure', False), (1, 'width', 1), (2, 'elapsed', 8)]:
            data = deepcopy(device)
            data['rotated_captions']['privada']['rotation'][index][field] = value
            with self.subTest(field=field), self.assertRaisesRegex(ValueError, 'giro'):
                review.check_rotation(data, self.apk)

    def test_subtitle_use_does_not_hide_a_pause_or_volume_change(self):
        device = review.read('android-16.json')
        review.check_external_captions(device, self.apk)
        for field in ('volume', 'focus', 'gap'):
            data = deepcopy(device)
            trial = data['simultaneous_captions']['normal']
            if field == 'volume':
                trial['volume_after'] = ['Muted: true']
            elif field == 'focus':
                trial['focus'].append('cambio=-2')
            else:
                trial['audio']['max_packet_gap_s'] = 1.0
            with self.subTest(field=field), self.assertRaises(ValueError):
                review.check_external_captions(data, self.apk)

    def test_rejects_false_pauses_and_reading_against_other_build(self):
        review.check_reading(self.android, self.apk)
        for name in ('reader', 'reader_reference', 'simultaneous_reader'):
            for field, value in [('private', False), ('paused_drift_seconds', .3), ('sha256', 'otro'),
                                 ('reading_samples', 2), ('loads', {'document': 2}), ('native_reader', False)]:
                data = deepcopy(self.android)
                data[name]['privada'][field] = value
                with self.subTest(name=name, field=field), self.assertRaises(ValueError):
                    review.check_reading(data, self.apk)

    def test_reader_requires_coverage_and_silence_through_rotation(self):
        for issue in ('turn', 'gap', 'tone', 'focus', 'outside', 'replay'):
            data = deepcopy(self.android)
            sample = data['reader']['normal']
            if issue == 'turn':
                sample['rotation'][1]['secure'] = True
            elif issue == 'gap':
                sample['pcm']['max_packet_gap_s'] = 1
            elif issue == 'tone':
                sample['pcm']['signal_dbfs']['730'] = -51
            elif issue == 'focus':
                data['simultaneous_reader']['normal']['focus'].append('cambio=-2')
            elif issue == 'outside':
                sample['pcm']['events_s']['paused'] = 15
            else:
                sample['paused'][1] = False
            with self.subTest(issue=issue), self.assertRaises(ValueError):
                review.check_reading(data, self.apk)

    def test_reader_reference_is_independent_and_keeps_the_same_video(self):
        for issue in ('audio', 'hash', 'duplicate'):
            data = deepcopy(self.android)
            reference = data['reader_reference']['normal']
            if issue == 'audio':
                reference['reference']['reference_audio_streams'] = 1
            elif issue == 'hash':
                reference['reference']['reference_video_sha256'] = '0'*64
            else:
                reference['pcm'] = data['reader']['normal']['pcm']
            with self.subTest(issue=issue), self.assertRaises(ValueError):
                review.check_reading(data, self.apk)

    def test_memory_comparison_distinguishes_builds_and_all_sixty_readings(self):
        source = review.read('memoria-17.json')
        review.check_memory(self.apk,source)
        for issue in ('identity','hash','repeat','count','memory'):
            data = deepcopy(source)
            if issue == 'identity':
                data['initial_apk'] = self.apk
            elif issue == 'hash':
                data['after']['sha256'] = data['before']['sha256']
            elif issue == 'repeat':
                data['after']['cycles'] = data['before']['cycles']
            elif issue == 'count':
                data['after']['cycles'].pop()
            else:
                data['after']['idle_after_15s']['native_kib'] = -1
            with self.subTest(issue=issue), self.assertRaises(ValueError):
                review.check_memory(self.apk,data)

    def test_packet_stage_counts_are_complete_and_chronological(self):
        original = review.read('lectura-15.json')
        review.check_phases(self.android, self.apk, original)
        for problem in ('time','count','repeat','missing','swap','offset'):
            report = deepcopy(original)
            first, second = report['rounds']
            detail = first[0]['pcm']['by_packet']
            if problem == 'time':
                detail['stages'][0]['last_packet_s'] = 3
            elif problem == 'count':
                detail['stages'][1]['samples_per_channel'] -= 1
            elif problem == 'repeat':
                second[3] = first[0]
            elif problem == 'missing':
                second.pop()
            elif problem == 'swap':
                second.reverse()
            else:
                detail['origin_delay_s'] = .1
            with self.subTest(problem=problem), self.assertRaises(ValueError):
                review.check_phases(self.android, self.apk, report)

    def test_reopenings_reject_extra_views_lost_position_and_reloads(self):
        source = review.read('ciclos-15.json')
        review.check_reopenings(15, self.apk, source)
        for fault in ('views','restart','duplicate','reset','private','document'):
            sessions = deepcopy(source)
            entry = sessions['privada']
            row = entry['cycles'][4]
            if fault == 'views':
                row['reading']['webviews'] = 2
            elif fault == 'restart':
                entry['document_loads'] += 1
            elif fault == 'duplicate':
                entry['cycles'][-1] = entry['cycles'][0]
            elif fault == 'reset':
                row['visible'] = [1,2,3]
            elif fault == 'private':
                row['secure'] = False
            else:
                entry['document_sha256'] = '0'*64
            with self.subTest(fault=fault), self.assertRaises(ValueError):
                review.check_reopenings(15, self.apk, sessions)

    def test_incomplete_reading_must_have_a_real_gap_and_no_hidden_signal(self):
        android = review.read('android-17.json')
        original = review.read('lectura-17.json')
        review.check_phases(android, self.apk, original)
        self.assertTrue(original['incomplete'])
        for fault in ('duplicate','substitute','valid','peak','tone','identity'):
            report = deepcopy(original)
            attempt = report['incomplete'][0]
            sample = attempt['trial']['pcm']
            if fault == 'duplicate':
                report['incomplete'].append(deepcopy(attempt))
            elif fault == 'substitute':
                attempt['case'] = '3-base-privada'
            elif fault == 'valid':
                sample['sparse'] = False
            elif fault == 'peak':
                sample['peak_int'] = 400
                sample['peak_dbfs'] = review.dbfs(400/32768)
                sample['by_packet']['stages'][-1]['peak_int'] = 400
            elif fault == 'tone':
                sample['signal_dbfs']['730'] = -50
            else:
                attempt['trial']['sha256'] = 'otro'
            with self.subTest(fault=fault), self.assertRaises(ValueError):
                review.check_phases(android, self.apk, report)

    def test_preview_upgrade_requires_exact_earlier_and_new_installers(self):
        trial = self.android['preview_upgrade']
        review.check_upgrade(15, trial, self.apk)
        for field in ('earlier_sha256', 'sha256', 'certificate_sha256', 'package'):
            with self.subTest(field=field), self.assertRaises(ValueError):
                review.check_upgrade(15, {**trial, field:'otro'}, self.apk)

    def test_missing_or_repeated_large_text_review_is_rejected(self):
        layouts = deepcopy(self.android['interface'])
        review.check_interface(layouts)
        layouts['maxima'][-1] = layouts['maxima'][0]
        with self.assertRaises(ValueError):
            review.check_interface(layouts)


if __name__ == '__main__':
    unittest.main()
