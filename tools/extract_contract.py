#!/usr/bin/env python3
"""Сжимает openapi.json из релиза pfREST до полей и привилегий, которые использует приложение.

Использование: tools/extract_contract.py openapi.json v2.11.2 > app/src/test/resources/pfrest-contract.json
"""
import json
import re
import sys

PATHS = [
    "system/version", "status/system", "status/interfaces", "status/gateways", "status/services",
    "status/dhcp_server/leases", "status/openvpn/servers", "status/openvpn/clients", "status/ipsec/sas",
    "status/wireguard/tunnels", "firewall/rules", "firewall/aliases", "status/logs/firewall",
]


def main():
    spec = json.load(open(sys.argv[1], encoding="utf-8"))

    def resolve(schema):
        """Раскрывает $ref и allOf в {type, properties, items}."""
        out = {"properties": {}}
        parts = list(schema.get("allOf", []))
        if "$ref" in schema:
            parts.append(spec["components"]["schemas"][schema["$ref"].rsplit("/", 1)[1]])
        for part in parts:
            sub = resolve(part)
            out["properties"].update(sub.pop("properties"))
            out.update(sub)
        out["properties"].update(schema.get("properties", {}))
        out.update({k: schema[k] for k in ("type", "items") if k in schema})
        return out

    def shape(schema):
        s = resolve(schema)
        if s.get("type") == "array":
            return [shape(s.get("items", {}))]
        if s["properties"]:
            return {k: shape(v) for k, v in sorted(s["properties"].items())}
        return s.get("type", "any")

    result = {}
    for path in PATHS:
        get = spec["paths"][f"/api/v2/{path}"]["get"]
        body = get["responses"]["200"]["content"]["application/json"]["schema"]
        privileges = re.search(r"Allowed privileges\*\*: \[ (.*?) \]", get["description"]).group(1).split(", ")
        result[path] = {"privileges": privileges, "data": shape(resolve(body)["properties"]["data"])}
    json.dump({"pfrest": sys.argv[2], "endpoints": result}, sys.stdout, indent=1, ensure_ascii=False)
    print()


main()
