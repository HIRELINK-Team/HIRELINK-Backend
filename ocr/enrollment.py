import re
import unicodedata

from recognition import UnreadableDocument, reading_lines
from student_document_errors import UnreadableStudentFields


SCHOOL_NAME = re.compile(r"[가-힣A-Za-z0-9 ·.\-]+(?:대학교|University)(?:\s*[가-힣A-Za-z]+캠퍼스)?(?:\s*총장)?", re.I)


def school_text(text):
    return re.sub(r"(?<=[가-힣])\s+(?=[가-힣])", "", unicodedata.normalize("NFKC", text)).strip()


def enrollment_reading_lines(result):
    # Keep the school label/value in reading order, but do not merge a logo
    # with an adjacent address or its English translation.
    boxes = []
    for text, polygon in zip(result["rec_texts"], result["rec_polys"]):
        ys = [float(p[1]) for p in polygon]
        boxes.append((sum(ys) / len(ys), min(float(p[0]) for p in polygon),
                      max(ys) - min(ys), text, polygon))
    rows = []
    for y, x, height, text, polygon in sorted(boxes, key=lambda b: (b[0], b[1])):
        if rows and abs(y - rows[-1][0]) <= max(height, rows[-1][1]) * 0.6:
            rows[-1][2].append((x, text, polygon))
        else:
            rows.append((y, height, [(x, text, polygon)]))
    lines = []
    for _, _, row in rows:
        row = sorted(row, key=lambda b: b[0])
        names = [text for _, text, _ in row if SCHOOL_NAME.fullmatch(school_text(text))]
        if not names:
            lines.append(" ".join(text for _, text, _ in row))
            continue
        korean = any(re.search(r"[가-힣]", text) for text in names)
        for _, text, _ in row:
            # Only a co-located English translation is redundant. A separate
            # school elsewhere remains a conflicting candidate.
            if text in names and korean and not re.search(r"[가-힣]", text):
                continue
            lines.append(text)
    return lines


def enrollment_issuer_lines(result):
    # The printed issuer is stronger evidence than a stylized university logo.
    return [line for line in reading_lines(result)
            if SCHOOL_NAME.fullmatch(school_text(line)) and school_text(line).endswith("총장")]


def extract_enrollment(pages):
    lines = [" ".join(unicodedata.normalize("NFKC", line).split()) for page in pages for line in page]
    text = "\n".join(lines)
    if not re.search(r"재\s*학\s*증\s*명\s*서|certificate\s+of\s+(?:enrollment|registration)", text, re.I):
        raise UnreadableDocument()
    years, semesters, schools, campuses = set(), set(), set(), set()
    labeled_schools, issuers = set(), set()
    # OCR이 학사 일정을 여러 줄로 나누어도 개인 학기 수로 취급하지 않는다.
    personal = re.sub(r"\d{4}\s*(?:학년도|년도|년|academic\s+year)\s*(?:제\s*)?\d+\s*학기", "", text, flags=re.I)
    personal = re.sub(r"(?:학년도|academic\s+year)\s*[:：]?\s*\d{4}\s*(?:제\s*)?\d+\s*학기", "", personal, flags=re.I)
    personal = re.sub(r"academic\s+year\s*[:：]?\s*\d{4}(?:\s*[-/]\s*\d{2,4})?", "", personal, flags=re.I)
    # A preceding number must be on the same line as '학년': an address or
    # identifier on the previous line is not another grade-level candidate.
    for pattern in (r"(?<!\d)(\d+)[^\S\r\n]*학\s*년(?!\s*(?:도|[:：]))", r"학\s*년(?!\s*도)\s*[:：]?\s*(\d+)(?!\d)",
                    r"\byear\s*[:：]\s*(\d+)\b", r"\b(\d+)(?:st|nd|rd|th)?\s+year\b"):
        years.update(int(value) for value in re.findall(pattern, personal, re.I))
    for pattern in (r"(?<!\d)(\d+)\s*학\s*기", r"(?:이수|등록|재학|수료|현재|총)\s*학\s*기\s*(?:수)?\s*[:：]?\s*(\d+)(?!\d)",
                    r"(?:completed|current|registered|total)\s+semesters?\s*[:：]?\s*(\d+)\b"):
        semesters.update(int(value) for value in re.findall(pattern, personal, re.I))
    for index, line in enumerate(lines):
        # Korean issuer names are often printed with a space between every
        # character. Normalize only school candidates, not personal fields.
        school_line = school_text(line)
        school = re.match(r"(?:대학교|대학명|학교명|학교|university)\s*[:：]\s*(.*)$", school_line, re.I)
        if school:
            value = school.group(1) or (lines[index + 1] if index + 1 < len(lines) else "")
            if value:
                schools.add(school_text(value))
                labeled_schools.add(school_text(value))
        elif SCHOOL_NAME.fullmatch(school_line):
            schools.add(re.sub(r"\s*총장$", "", school_line))
            if school_line.endswith("총장"):
                issuers.add(re.sub(r"\s*총장$", "", school_line))
        campus = re.match(r"(?:캠퍼스|campus)\s*[:：]\s*(.+)$", line, re.I)
        if campus:
            campuses.add(re.sub(r"\s*캠퍼스$", "", campus.group(1)))
        for value in re.findall(r"([가-힣A-Za-z]+)\s*캠퍼스", line):
            campuses.add(value)
    if issuers:
        schools = issuers | labeled_schools
    missing = []
    if len(schools) != 1 or any(not school.strip() or len(school) > 150 for school in schools):
        missing.append("universityName")
    if len(years) > 1 or (years and min(years) < 1) or (not years and (len(semesters) != 1 or min(semesters) < 1)):
        missing.append("gradeLevelOrSemesterCount")
    if missing:
        raise UnreadableStudentFields(*missing)
    if len(campuses) > 1:
        raise UnreadableDocument()
    year = next(iter(years)) if years else None
    semester = next(iter(semesters)) if not years else None
    school = next(iter(schools))
    campus = next(iter(campuses)) if campuses else None
    if campus and len(campus) > 150:
        raise UnreadableDocument()
    return {"universityName": school, "campusName": campus, "gradeLevel": year, "semesterCount": semester}
