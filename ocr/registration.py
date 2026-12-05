"""Conservative extraction: ambiguous or unlabelled fields require another capture."""
import re
from datetime import date

from recognition import UnreadableDocument


DATE = re.compile(r"(?<!\d)(\d{4})\s*[.\-/]\s*(\d{1,2})\s*[.\-/]\s*(\d{1,2})(?!\d)")
# OCR transcribes the printed number; the caller validates identity and eligibility.
NUMBER = re.compile(r"(?<!\d)(\d{6})\s*-?\s*(\d{7})(?!\d)")
LABELS = {
    "registrationNumber": r"(?:외\s*국\s*인\s*)?등\s*록\s*번\s*호|(?:Alien\s*)?Registration\s*(?:Number|No\.?)",
    "name": r"성\s*명|(?:Full\s*)?Name",
    "nationality": r"국\s*적(?:\s*/\s*지\s*역)?|국\s*가\s*/?\s*지\s*역|Nationality|Country(?:\s*/\s*Region)?",
    "visaCode": r"체\s*류\s*자\s*격|Status(?:\s*of\s*Stay)?|Visa(?:\s*Type)?",
    "issueDate": r"발\s*급\s*(?:일\s*자|연\s*월\s*일|일)|Date\s*of\s*Issue|Issue\s*Date",
}
ALL_LABELS = re.compile("|".join(LABELS.values()), re.I)
EXPIRY_LABEL = re.compile(r"체\s*류\s*(?:기\s*간\s*)?만\s*료\s*일|영\s*주\s*증\s*유\s*효\s*기\s*간|Card\s*Expires|Expiry\s*Date|Expiration\s*Date|Period\s*of\s*Stay", re.I)
TABLE_HEADER = re.compile(r"허\s*가\s*(?:일\s*자|일)|Date\s*of\s*Permission", re.I)
END_HEADER = re.compile(r"만\s*료\s*(?:일\s*자|일)|Date\s*of\s*Expiry|Expiry\s*Date", re.I)
SECTION_END = re.compile(r"체\s*류\s*지|Address|일\s*련\s*번\s*호|Serial|발\s*급", re.I)
SERIAL_LABEL = re.compile(r"일\s*련\s*번\s*호|Serial\s*(?:Number|No\.?)|Card\s*(?:Number|No\.?)", re.I)
BACK_LABELS = re.compile("|".join([EXPIRY_LABEL.pattern, SERIAL_LABEL.pattern, SECTION_END.pattern,
                                  r"신\s*고\s*일|Report\s*Date"]), re.I)


def single(values):
    values = set(values)
    if len(values) != 1:
        raise UnreadableDocument()
    return next(iter(values))


def dates(text):
    try:
        return [date(*(int(part) for part in match.groups())) for match in DATE.finditer(text)]
    except ValueError:
        raise UnreadableDocument() from None


def labelled_values(lines, pattern, boundaries=ALL_LABELS):
    label = re.compile(pattern, re.I)
    translated_label = re.compile(r"^(?:\(\s*)?(?:" + pattern + r")(?:\s*\))?", re.I)
    values = []
    for index, line in enumerate(lines):
        match = label.search(line)
        if match:
            value = line[match.end():].lstrip(" :：/)")
            # A translated heading may be on the same row or the next row.
            for offset in range(3):
                while duplicate := translated_label.match(value):
                    value = value[duplicate.end():].lstrip(" :：/)")
                if value or offset == 2 or index + offset + 1 >= len(lines):
                    break
                value = lines[index + offset + 1].strip()
            value = boundaries.split(value, maxsplit=1)[0].strip(" :：/•·").rstrip(" (")
            if value:
                values.append(value)
    return values


def labelled(lines, pattern):
    return single(labelled_values(lines, pattern))


def extract_front(pages):
    if len(pages) != 1:
        raise UnreadableDocument()
    lines = pages[0]
    title = " ".join(lines)
    if not re.search(r"외\s*국\s*인\s*등\s*록\s*증|영\s*주\s*증|(?:Alien\s*Registration|Residence|Permanent\s*Resident)\s*Card", title, re.I):
        raise UnreadableDocument()
    number_match = NUMBER.fullmatch(labelled(lines, LABELS["registrationNumber"]))
    if not number_match:
        raise UnreadableDocument()
    number = "".join(number_match.groups())
    names = labelled_values(lines, LABELS["name"])
    # Cards may print an additional parenthesized Korean transliteration.
    primary_names = [value for value in names if not re.fullmatch(r"\([가-힣\s]+\)", value)]
    name = single(primary_names or names)
    nationality = labelled(lines, LABELS["nationality"])
    visa = labelled(lines, LABELS["visaCode"])
    description = re.fullmatch(r"[가-힣A-Za-z ]+\s*\(\s*([A-Z]\s*-\s*[0-9]{1,2}(?:\s*-\s*[0-9]{1,2})?)\s*\)", visa, re.I)
    if description:
        visa = description[1]
    if not re.fullmatch(r"[A-Z]\s*-\s*[0-9]{1,2}(?:\s*-\s*[0-9]{1,2})?", visa, re.I):
        raise UnreadableDocument()
    issued = single(dates(labelled(lines, LABELS["issueDate"])))
    return {"name": name, "nationality": nationality,
            "visaCode": re.sub(r"\s", "", visa).upper(),
            "registrationNumber": number, "issueDate": issued.isoformat()}


def extract_back(pages):
    if len(pages) != 1:
        raise UnreadableDocument()
    lines = pages[0]
    expiries, serials, rows, outside_table = [], [], [], []
    in_table = False
    for index, line in enumerate(lines):
        if TABLE_HEADER.search(line):
            header = line + (" " + lines[index + 1] if index + 1 < len(lines) else "")
            if not END_HEADER.search(header):
                raise UnreadableDocument()
            in_table = True
            continue
        if SECTION_END.search(line):
            in_table = False
        if in_table:
            values = dates(line)
            if values:
                if len(values) != 2 or values[1] < values[0]:
                    raise UnreadableDocument()
                rows.append(tuple(values))
            elif re.search(r"\d", line):
                raise UnreadableDocument()
        else:
            outside_table.append(line)
    for value in labelled_values(lines, SERIAL_LABEL.pattern, BACK_LABELS):
        compact = re.sub(r"\s", "", value)
        if not re.fullmatch(r"(?:[0-9]{11}|[0-9]-[0-9]{3}-[0-9]{3}-[0-9]{4})", compact):
            raise UnreadableDocument()
        serials.append(compact.replace("-", ""))
    if any(SERIAL_LABEL.search(line) for line in lines) and not serials:
        raise UnreadableDocument()
    for value in labelled_values(outside_table, EXPIRY_LABEL.pattern, BACK_LABELS):
        values = dates(value)
        if len(values) not in (1, 2) or (len(values) == 2 and values[1] < values[0]):
            raise UnreadableDocument()
        expiries.append(values[-1])
    if rows:
        latest_permission = max(start for start, _ in rows)
        expiries.append(single(end for start, end in rows if start == latest_permission))
    expiry = single(expiries)
    serial = single(serials) if serials else None
    result = {"stayExpiresOn": expiry.isoformat(), "serialNumber": serial}
    if rows:
        result["permitDate"] = latest_permission.isoformat()
    # Report dates belong to the address table, never to the stay-period table.
    report_dates = []
    in_address, in_reports = False, False
    for line in lines:
        if re.search(r"체\s*류\s*지|Address", line, re.I):
            in_address = True
        if in_address and re.search(r"신\s*고\s*일|Report\s*Date", line, re.I):
            in_reports = True
        if in_reports:
            if re.search(r"유효|취업|민원|hikorea|일\s*련|Serial", line, re.I):
                break
            # A table row starts with its date; dates embedded in addresses are ignored.
            match = DATE.match(line.strip())
            if match:
                report_dates.extend(dates(match.group()))
    if report_dates:
        result["reportDate"] = max(report_dates).isoformat()
    return result
