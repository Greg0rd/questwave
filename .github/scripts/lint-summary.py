#!/usr/bin/env python3
"""Prints a short summary of an Android lint XML report: counts per severity and
issue id, and every Fatal/Error issue with its location. Usage: lint-summary.py report.xml"""
import collections
import sys
import xml.etree.ElementTree as ET

issues = ET.parse(sys.argv[1]).getroot().findall("issue")
by_severity = collections.Counter(i.get("severity") for i in issues)
print("Lint issues by severity:", dict(by_severity))

by_id = collections.Counter((i.get("severity"), i.get("id")) for i in issues)
print("\nCount per issue id:")
for (severity, issue_id), count in sorted(by_id.items(), key=lambda kv: (kv[0][0] != "Fatal", kv[0][0] != "Error", -kv[1])):
    print(f"  {count:4d}  {severity:8s} {issue_id}")

print("\nFatal and Error issues:")
for issue in issues:
    if issue.get("severity") in ("Fatal", "Error"):
        loc = issue.find("location")
        where = f'{loc.get("file")}:{loc.get("line")}' if loc is not None else "?"
        print(f'  [{issue.get("id")}] {where}\n      {issue.get("message")}')
