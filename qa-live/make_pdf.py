from pathlib import Path

pages = [["Field workbook", "Course reference material."],
         ["Assignment: Cobalt Finch 73", "Deadline: 2026-12-19 18:40 KST",
          "Submit one TSV file.", "Count blue tiles and record the median width."]]
objects = [b"<< /Type /Catalog /Pages 2 0 R >>",
           b"<< /Type /Pages /Count 2 /Kids [4 0 R 6 0 R] >>",
           b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"]
for i, lines in enumerate(pages):
    objects.append(f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F 3 0 R >> >> /Contents {5+2*i} 0 R >>".encode())
    stream = ("BT /F 14 Tf 50 770 Td 21 TL " + " T* ".join(f"({s}) Tj" for s in lines) + " ET").encode()
    objects.append(f"<< /Length {len(stream)} >>\nstream\n".encode() + stream + b"\nendstream")
data = bytearray(b"%PDF-1.4\n")
offsets = [0]
for i, obj in enumerate(objects, 1):
    offsets.append(len(data))
    data.extend(f"{i} 0 obj\n".encode() + obj + b"\nendobj\n")
xref = len(data)
data.extend(f"xref\n0 {len(offsets)}\n0000000000 65535 f \n".encode())
for offset in offsets[1:]:
    data.extend(f"{offset:010d} 00000 n \n".encode())
data.extend(f"trailer\n<< /Size {len(offsets)} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode())
Path(__file__).with_name("workbook.pdf").write_bytes(data)
