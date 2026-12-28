#!/usr/bin/env python3
"""Turn ffmpeg's command-line main() into a re-entrant, cancellable function.

iOS apps can't spawn processes, so the converter runs in-process. Each edit
asserts that it matched, so an FFmpeg upgrade fails loudly instead of silently.
"""
import pathlib, re, sys

root = pathlib.Path(sys.argv[1]) / "fftools"
path = root / "ffmpeg.c"
src = path.read_text()
if "transformer_ffmpeg_main" in src:
    sys.exit(0)

def sub(old, new):
    global src
    assert src.count(old) == 1, (src.count(old), old)
    src = src.replace(old, new)

sub("static volatile int received_sigterm = 0;",
    "atomic_int transformer_cancel = 0;\n"
    "_Atomic int64_t transformer_position = 0;\n"
    "static volatile int received_sigterm = 0;")
# Never touch the host app's signal handlers or terminal.
sub("void term_init(void)\n{", "void term_init(void)\n{\n    return;")
sub("    return received_nb_signals > atomic_load(&transcode_init_done);",
    "    return atomic_load(&transformer_cancel) != 0;")
sub("        int64_t cur_time= av_gettime_relative();\n",
    "        int64_t cur_time= av_gettime_relative();\n"
    "        atomic_store(&transformer_position, transcode_ts);\n"
    "        if (atomic_load(&transformer_cancel)) break;\n")
sub("    static int64_t last_time = -1;\n    static int first_report = 1;",
    "    int64_t last_time = -1;\n    int first_report = 1;")
sub("    ffmpeg_cleanup(ret);\n", "    if (atomic_load(&transformer_cancel)) ret = 255;\n    ffmpeg_cleanup(ret);\n")

# Options are file-scope globals that keep their value between runs: put every
# initialised one back to its default.
opt = (root / "ffmpeg_opt.c").read_text()
defaults = re.findall(
    r"^(static )?(int64_t|int|float|enum VideoSyncMethod) (\w+)\s*=\s*([^;]+);", opt, re.M)
assert len(defaults) > 20, len(defaults)
(root / "ffmpeg_opt.c").write_text(
    opt + "\nvoid transformer_reset_options(void);\nvoid transformer_reset_options(void)\n{\n"
    + "".join(f"    {n} = {v};\n" for _, _, n, v in defaults)
    + "    filter_hw_device = NULL;\n}\n")

sub("int main(int argc, char **argv)\n{",
    """void transformer_reset_options(void);
int transformer_ffmpeg_main(int argc, char **argv);
int transformer_ffmpeg_main(int argc, char **argv)
{""")
sub("    init_dynload();\n",
    """    transformer_reset_options();
    atomic_store(&nb_output_dumped, 0);
    atomic_store(&transcode_init_done, 0);
    atomic_store(&transformer_cancel, 0);
    atomic_store(&transformer_position, 0);
    received_sigterm = received_nb_signals = ffmpeg_exited = 0;
    copy_ts_first_pts = AV_NOPTS_VALUE;
    nb_input_files = nb_output_files = nb_filtergraphs = nb_decoders = 0;
    vstats_file = NULL;
    progress_avio = NULL;

    init_dynload();
""")
path.write_text(src)
