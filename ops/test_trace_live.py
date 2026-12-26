from pathlib import Path
from tempfile import TemporaryDirectory
from threading import Lock, Thread
import time
import unittest
from unittest.mock import patch
from trace_live import Live


class LiveTest(unittest.TestCase):
    @patch('trace_live.send')
    def test_restart_rotation_isolation(self,send):
        with TemporaryDirectory() as folder:
            root=Path(folder)
            source=root/'mms-material-service.log'
            def line(team,count,status):
                return f"trace_id={'a'*32} INFO org.mms.flow.FlowController stock_count_review tenant={team} count={count} outcome={status} duration_ms=2\n"
            def run(expected):
                live=Live(root,None,[],Lock(),None)
                live.endpoint='test'
                live.tenant='fm-1'
                live.persistent=True
                worker=Thread(target=live.follow)
                worker.start()
                try:
                    for _ in range(50):
                        if send.call_count>=expected or live.error:
                            break
                        time.sleep(.02)
                finally:
                    live.stop.set()
                    worker.join(2)
                self.assertIsNone(live.error)
                self.assertEqual(send.call_count,expected)
                return live.failed
            source.write_text(line(1,7,'rollback')+line(2,7,'approved'))
            self.assertEqual(run(1),{'7'})
            with source.open('a') as out:
                out.write(line(1,8,'approved'))
            self.assertEqual(run(2),{'7'})
            source.rename(root/'rotated')
            source.write_text(line(1,7,'approved'))
            self.assertEqual(run(3),set())

    def test_export_error_unhealthy(self):
        with TemporaryDirectory() as folder:
            live=Live(Path(folder),None,[],Lock(),None)
            live.tenant='fm-1'
            live.follow()
            self.assertIsInstance(live.error,FileNotFoundError)
