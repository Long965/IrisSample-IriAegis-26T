"""Build the shareable integration report from the current integration guide."""

from pathlib import Path

from docx import Document
from docx.shared import Inches, Pt


ROOT = Path(__file__).resolve().parent
SOURCE = ROOT / "integration-backend-android.md"
OUTPUT = ROOT / "Bao-cao-chi-tiet-tich-hop-Nhom-1-Nhom-2.docx"


def main() -> None:
    document = Document()
    section = document.sections[0]
    section.top_margin = Inches(0.8)
    section.bottom_margin = Inches(0.8)
    normal = document.styles["Normal"]
    normal.font.name = "Arial"
    normal.font.size = Pt(10)

    in_code = False
    for raw in SOURCE.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if line.startswith("```"):
            in_code = not in_code
            continue
        if not line:
            continue
        if line.startswith("# "):
            document.add_heading(line[2:], 0)
        elif line.startswith("## "):
            document.add_heading(line[3:], 1)
        elif len(line) > 3 and line[0].isdigit() and line[1:3] == ". ":
            document.add_paragraph(line[3:], style="List Number")
        elif in_code:
            paragraph = document.add_paragraph(line)
            paragraph.style = "No Spacing"
            for run in paragraph.runs:
                run.font.name = "Consolas"
        else:
            document.add_paragraph(line)

    document.add_heading("Trạng thái kiểm chứng", 1)
    document.add_paragraph(
        "Đã build app gốc và chạy bộ unit test. Kiểm thử chung hai thiết bị "
        "vẫn cần URL server test và tài khoản có quyền do Nhóm 1 cung cấp. "
        "Kết quả mới phải được ghi lại sau khi chạy với server đó."
    )
    document.save(OUTPUT)
    print(OUTPUT)


if __name__ == "__main__":
    main()
