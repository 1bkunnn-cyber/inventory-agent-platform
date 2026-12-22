"""MCP stdio adapter. Each client process is bound to one user's short-lived session."""
import json,os,urllib.request,urllib.parse,urllib.error
from mcp.server.fastmcp import FastMCP
from pydantic import Field
from typing import Annotated

mcp=FastMCP('warehouse')
origin=os.getenv('MMS_API','http://127.0.0.1:19999/api')
if origin not in ('http://127.0.0.1:19999/api','http://127.0.0.1:25173/api'):
    raise ValueError('Use an isolated loopback gateway')
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args):return None
opener=urllib.request.build_opener(urllib.request.ProxyHandler({}),NoRedirect())
def get(path):
    token=os.environ.get('MMS_SESSION_TOKEN')
    if not token:raise ValueError('Login required')
    req=urllib.request.Request(origin+path,headers={'Authorization':'Bearer '+token})
    try:
        with opener.open(req,timeout=6) as r:
            data=json.load(r)
        return data['data'] if isinstance(data,dict) and 'data' in data else data
    except urllib.error.HTTPError as exc:
        raise ValueError('Gateway rejected request: '+str(exc.code)) from None

@mcp.tool()
def inventory(material_id:Annotated[int,Field(gt=0)]) -> dict:
    """Read one material balance using the session identity."""
    record=get('/materials/'+str(material_id))
    return {k:record[k] for k in ['id','name','quantity','lowStock']}

@mcp.tool()
def movements(material_id:Annotated[int,Field(gt=0)]) -> list[dict]:
    """Manager-only last five inventory ledger entries."""
    return get('/materials/ledger?size=5&materialId='+str(material_id))

@mcp.tool()
def handbook(query:Annotated[str,Field(min_length=1,max_length=300)]) -> list[dict]:
    """Search handbook sections visible to the user."""
    return get('/ai/knowledge?'+urllib.parse.urlencode({'q':query}))

if __name__=='__main__':mcp.run(transport='stdio')
