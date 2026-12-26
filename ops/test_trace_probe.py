import unittest
from types import SimpleNamespace
from unittest.mock import patch

try:
    import trace_probe
except ModuleNotFoundError as error:
    if not error.name.startswith('opentelemetry'):
        raise
    trace_probe=None


@unittest.skipUnless(trace_probe,'Install optional tracing dependencies')
class TraceTest(unittest.TestCase):
    def test_no_payload(self):
        s=SimpleNamespace(name='UPDATE',attributes=[
            SimpleNamespace(key='db.statement',value=SimpleNamespace(
                string_value="UPDATE probe_trial.flow_stock_count SET note='private'"))])
        self.assertEqual(trace_probe.safe_name(s),'UPDATE flow_stock_count')
        s.name='POST /tenant/42?token=secret'
        s.attributes=[]
        self.assertEqual(trace_probe.safe_name(s),'POST')

    def test_disconnected(self):
        def span(service,kind,name,id,parent):
            return dict(service=service,kind=kind,name=name,id=id,parent=parent,status=2,trace='a',ms=1)
        spans=[span('flow-gateway',2,'POST','1',''),
               span('flow-material',2,'POST','2','missing'),
               span('flow-material',3,'UPDATE flow_stock_count','3','2')]
        success=[dict(s,trace='b',status=0) for s in spans]
        success[1]['parent']='1'
        success.append(dict(success[-1],id='4',name='INSERT flow_adjustment'))
        with patch('builtins.print'), patch('pathlib.Path.write_text'):
            with self.assertRaises(RuntimeError):
                trace_probe.verify(spans+success)
            spans[1]['parent']='1'
            trace_probe.verify(spans+success)
