"""Resolve static localized UI calls for legacy source-contract assertions."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

RES = Path(__file__).resolve().parents[1] / "app/src/main/res/values/strings_interface.xml"
STRINGS = {e.attrib["name"]:e.text or "" for e in ET.parse(RES).getroot()}
def resolve_static_ui(text):
    return re.sub(r'(?:(?:androidx\.compose\.ui\.res\.)?stringResource)\(R\.string\.([a-zA-Z0-9_]+)\)',
                  lambda m: '"' + STRINGS[m[1]] + '"' if m[1] in STRINGS else m[0], text)
