#!/usr/bin/env python3
"""Turn 7-Zip's console program into an in-process function (see patch-fftools.py for why)."""
import pathlib, re, sys

root = pathlib.Path(sys.argv[1]) / "CPP"

def patch(name, *edits):
    path = root / name
    text = path.read_bytes().decode("utf-8").replace("\r\n", "\n")
    for old, new in edits:
        assert text.count(old) == 1, (name, text.count(old), old)
        text = text.replace(old, new)
    path.write_text(text)

patch("Common/StdOutStream.h", (
    "  // void AttachStdStream(FILE *stream) { _stream  = stream; _streamIsOpen = false; }",
    "  void AttachStdStream(FILE *stream) { _stream = stream; }"))

patch("7zip/UI/Console/MainAr.cpp",
    ("int Z7_CDECL main\n(", "static int transformer_7z_main\n("),
    # Leave the host app's signal handlers alone.
    ("  NConsoleClose::CCtrlHandlerSetter ctrlHandlerSetter;\n", ""))
main = root / "7zip/UI/Console/MainAr.cpp"
main.write_text(main.read_text() + """
extern "C" int af_7z_run(int argc, char **argv, const char *log_path);
extern "C" void af_7z_cancel(void);

int af_7z_run(int argc, char **argv, const char *log_path)
{
  FILE *log = fopen(log_path, "w");
  if (!log)
    return NExitCode::kFatalError;
  NConsoleClose::g_BreakCounter = 0;
  g_StdOut.AttachStdStream(log);
  g_StdErr.AttachStdStream(log);
  const int res = transformer_7z_main(argc, argv);
  g_StdOut.AttachStdStream(stdout);
  g_StdErr.AttachStdStream(stderr);
  fclose(log);
  return res;
}

void af_7z_cancel(void) { NConsoleClose::g_BreakCounter = 1; }
""")

# libarchive carries its own, slightly different copy of the PPMd code under the same names.
for path in [*root.parent.glob("C/*.[ch]"), *root.rglob("*.cpp"), *root.rglob("*.h")]:
    text = path.read_bytes().decode("latin-1")
    renamed = re.sub(r"\bPpmd(\w*?)_", r"Z7Ppmd\1_", text)
    if renamed != text:
        path.write_bytes(renamed.encode("latin-1"))

mak = root / "7zip/7zip_gcc.mak"
mak.write_text(mak.read_text() + "\ntransformer_objects: $(OBJS)\n")
