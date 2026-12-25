"""Reads the text of an uploaded report. The file itself is never stored or run here."""

import io
import zipfile

import docx
import pypdf
from docx.table import Table

MAX_PAGES = 300
MAX_UNPACKED = 100_000_000
MAX_TEXT = 200_000


class Unreadable(ValueError):
    """The message says why, in words for the student who uploaded the file."""


def read(content: bytes) -> str:
    """The type is decided by the content, because a file name can say anything."""
    if content.startswith(b"%PDF-"):
        text = _pdf(content)
    elif content.startswith(b"PK\x03\x04"):
        text = _docx(content)
    else:
        raise Unreadable("Please upload a PDF or Word (.docx) file")
    text = "\n".join(line.rstrip() for line in text.replace("\x00", "").splitlines()).strip()
    if not text:
        raise Unreadable("No text was found. A scanned document has to be converted to text first")
    if len(text) > MAX_TEXT:
        raise Unreadable(f"The report is too long. The limit is {MAX_TEXT} characters")
    return text


def _pdf(content: bytes) -> str:
    try:
        reader = pypdf.PdfReader(io.BytesIO(content))
        if reader.is_encrypted:
            raise Unreadable("The PDF is protected by a password")
        if len(reader.pages) > MAX_PAGES:
            raise Unreadable(f"The PDF has more than {MAX_PAGES} pages")
        return "\n\n".join(page.extract_text() for page in reader.pages)
    except Unreadable:
        raise
    except Exception as error:  # damaged files fail in many ways, inside and outside pypdf
        raise Unreadable("The PDF could not be read. It may be damaged") from error


def _docx(content: bytes) -> str:
    try:
        with zipfile.ZipFile(io.BytesIO(content)) as archive:
            if sum(entry.file_size for entry in archive.infolist()) > MAX_UNPACKED:
                raise Unreadable("The Word file is too large when unpacked")
        blocks = []
        for block in docx.Document(io.BytesIO(content)).iter_inner_content():
            if isinstance(block, Table):
                blocks += [" | ".join(cell.text for cell in row.cells) for row in block.rows]
            else:
                blocks.append(block.text)
        return "\n".join(blocks)
    except Unreadable:
        raise
    except Exception as error:
        raise Unreadable("The Word file could not be read. It may be damaged") from error
