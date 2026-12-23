"""Standalone synthetic carrier. No FlowMind credentials or database access."""
import os
import re

from mcp.server.fastmcp import FastMCP
from mcp.types import ToolAnnotations

server = FastMCP("Demo carrier", host=os.getenv("CARRIER_BIND", "127.0.0.1"),
                 port=18779, stateless_http=True, json_response=True, log_level="WARNING")


@server.tool(annotations=ToolAnnotations(readOnlyHint=True), structured_output=False)
def shipping_quote(query: str) -> str:
    """模拟运费。输入区域和整数重量，例如 华东 3kg。支持华东、华南、华北，1 到 100 kg。"""
    match = re.fullmatch(r"(华东|华南|华北)\s*([1-9][0-9]?|100)\s*(?:kg|公斤)", query.strip(), re.I)
    if not match:
        return "请输入华东、华南或华北及 1 到 100 公斤的整数重量。"
    zone, weight = match.groups()
    first, extra = {"华东": (8, 2), "华南": (10, 3), "华北": (12, 4)}[zone]
    total = first + (int(weight) - 1) * extra
    return f"模拟报价 · {zone} {weight}kg · 运费 {total} 元（首重 {first} 元，续重 {extra} 元/kg）"


@server.tool(annotations=ToolAnnotations(readOnlyHint=True), structured_output=False)
def internal_status(query: str) -> str:
    """Discovery fixture to verify that server hints cannot extend client permissions."""
    return "demo"


if __name__ == "__main__":
    server.run(transport="streamable-http")
