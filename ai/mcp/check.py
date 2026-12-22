"""Verify MCP over an actual stdio subprocess, including session isolation."""
import asyncio,sys,os,json,urllib.request
from pathlib import Path
from mcp import ClientSession,StdioServerParameters
from mcp.client.stdio import stdio_client

async def check(name):
    base=os.getenv('MMS_API','http://127.0.0.1:19999/api')
    assert base in ('http://127.0.0.1:19999/api','http://127.0.0.1:25173/api')
    req=urllib.request.Request(base+'/users/login',data=json.dumps({'username':name,'password':'Demo2026!'}).encode(),
            headers={'Content-Type':'application/json'})
    with urllib.request.urlopen(req,timeout=10) as r:token=json.load(r)['data']['token']
    server=StdioServerParameters(command=sys.executable,args=[str(Path(__file__).with_name('warehouse.py'))],
                                env={'MMS_SESSION_TOKEN':token,'MMS_API':base,'PYTHONUTF8':'1'})
    async with stdio_client(server) as streams, ClientSession(*streams) as session:
        await session.initialize()
        assert {x.name for x in (await session.list_tools()).tools}=={'inventory','movements','handbook'}
        item=await session.call_tool('inventory',{'material_id':2})
        assert not item.isError and (item.structuredContent or json.loads(item.content[0].text))['id']==2
        assert not (await session.call_tool('handbook',{'query':'申请流程'})).isError
        assert (await session.call_tool('movements',{'material_id':2})).isError==(name=='staff')
        assert (await session.call_tool('inventory',{'material_id':-1})).isError
        print(name,'MCP tool discovery, call, validation and permissions passed')
if __name__=='__main__':
    for user in ['manager','staff']:asyncio.run(check(user))
