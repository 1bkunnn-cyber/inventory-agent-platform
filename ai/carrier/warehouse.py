"""Independent read-only MCP warehouse fixture with bearer authentication."""
import os
import secrets

import uvicorn
from mcp.server.fastmcp import FastMCP
from mcp.types import ToolAnnotations
from starlette.responses import Response

host = os.getenv("WAREHOUSE_BIND", "127.0.0.1")
server = FastMCP("Demo warehouse", host=host, port=18780, stateless_http=True,
                 json_response=True, log_level="WARNING")
token = os.getenv("FLOW_MCP_WAREHOUSE_TOKEN", "")


@server.tool(annotations=ToolAnnotations(readOnlyHint=True), structured_output=False)
def stock_lookup(query: str) -> str:
    """按 SKU 查询模拟可用库存。"""
    sku = query.strip().upper()
    stock = {"CAM-01": 18, "USB-02": 0, "MIC-03": 7}
    if sku not in stock:
        return "模拟仓库未收录该 SKU"
    return f"模拟仓库 · {sku} · 可用库存 {stock[sku]} 件"


app = server.streamable_http_app()


async def authenticated(scope, receive, send):
    if scope["type"] == "http":
        value = dict(scope["headers"]).get(b"authorization", b"")
        if not token or not secrets.compare_digest(value, ("Bearer " + token).encode()):
            return await Response(status_code=401)(scope, receive, send)
    await app(scope, receive, send)


if __name__ == "__main__":
    uvicorn.run(authenticated, host=host, port=18780, log_level="warning")
