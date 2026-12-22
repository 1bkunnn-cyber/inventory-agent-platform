"""Verify MCP over an actual stdio subprocess, including session isolation. Use --offline for local contract checks."""
import asyncio,sys,os,json,urllib.request
from pathlib import Path
from mcp import ClientSession,StdioServerParameters
from mcp.client.stdio import stdio_client

TOOLS={'inventory','movements','handbook','tenants','resources','documents'}

async def offline():
    from unittest.mock import patch
    import warehouse
    from mcp.server.fastmcp.exceptions import ToolError
    routes={'/flow/tenants':[{'id':1}],'/flow/1/resources':[{'tenantId':1,'id':3}],
            '/flow/1/documents':[{'tenantId':1,'id':7},{'tenantId':1,'id':8}]}
    assert {x.name for x in await warehouse.mcp.list_tools()}==TOOLS
    with patch.object(warehouse,'get',side_effect=routes.__getitem__) as get:
        assert warehouse.tenants()==[{'id':1}]
        assert warehouse.resources(1)[0]['id']==3
        assert warehouse.documents(1,8)==[{'tenantId':1,'id':8}]
        assert warehouse.documents(1,9)==[]
        routes['/flow/1/documents'].append({'tenantId':2,'id':10})
        try: warehouse.documents(1)
        except ValueError: pass
        else: raise AssertionError('tenant leak')
        get.reset_mock()
        for value in (0,-1,True,2**63,'../2'):
            try: await warehouse.mcp.call_tool('resources',{'tenant_id':value})
            except ToolError: pass
            else: raise AssertionError('invalid tenant accepted')
        get.assert_not_called()
    print('MCP offline discovery, routes, validation and isolation passed')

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
        assert {x.name for x in (await session.list_tools()).tools}==TOOLS
        async def rows(tool,**args):
            reply=await session.call_tool(tool,args)
            assert not reply.isError,tool
            return reply.structuredContent['result']
        memberships=await rows('tenants')
        assert any(t['id']==1 and t['role']==('ADMIN' if name=='manager' else 'MEMBER') for t in memberships)
        resources=await rows('resources',tenant_id=1)
        assert resources and all(r['tenantId']==1 for r in resources)
        docs=await rows('documents',tenant_id=1)
        assert all(d['tenantId']==1 for d in docs)
        if docs:
            assert await rows('documents',tenant_id=1,document_id=docs[0]['id'])==docs[:1]
        for tool in ('resources','documents'):
            for tenant in (0,9223372036854775807):
                assert (await session.call_tool(tool,{'tenant_id':tenant})).isError
        item=await session.call_tool('inventory',{'material_id':2})
        assert not item.isError and (item.structuredContent or json.loads(item.content[0].text))['id']==2
        assert not (await session.call_tool('handbook',{'query':'申请流程'})).isError
        assert (await session.call_tool('movements',{'material_id':2})).isError==(name=='staff')
        assert (await session.call_tool('inventory',{'material_id':-1})).isError
        print(name,'MCP tool discovery, call, validation and permissions passed')
if __name__=='__main__':
    if '--offline' in sys.argv:
        asyncio.run(offline())
    else:
        for user in ['manager','staff']:asyncio.run(check(user))
