"""Renders the still widget backgrounds from the live weather shader (WeatherShader.kt).

Usage: python tools/render_widget_backgrounds.py <path to Chrome or Edge>
Run it again after changing the shader. The effects match WeatherEffects.of in WeatherBackground.kt.
"""
import base64
import json
import pathlib
import re
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
SOURCE = ROOT / "app/src/main/java/com/example/wuwidget/cover/WeatherShader.kt"
OUTPUT = ROOT / "app/src/main/res/drawable-nodpi"

DAY, NIGHT, GREY = ("1B51A3", "2277BD"), ("0B1533", "24407A"), ("33475F", "4D6A86")
# Darker than on the weather screen: drops stand out more, and widget text is smaller.
WET = ("22344A", "3A546D")
# name: colours, (rain, fog, snow, sun), (stars, clouds, wind, lightning)
PICTURES = {
    "clear_day": (DAY, (0, 0, 0, 1), (0, 0, 0, 0)),
    "partly_day": (DAY, (0, 0, 0, 0.7), (0, 0.5, 0, 0)),
    "cloudy_day": (GREY, (0, 0, 0, 0), (0, 1, 0, 0)),
    "fog_day": (WET, (0, 1, 0, 0), (0, 0, 0, 0)),
    "rain_day": (WET, (0.8, 0, 0, 0), (0, 0.6, 0, 0)),
    "snow_day": (WET, (0, 0, 0.7, 0), (0, 0.5, 0, 0)),
    "clear_night": (NIGHT, (0, 0, 0, 0), (1, 0, 0, 0)),
    "partly_night": (NIGHT, (0, 0, 0, 0), (0.6, 0.5, 0, 0)),
    "cloudy_night": (NIGHT, (0, 0, 0, 0), (0, 1, 0, 0)),
    "fog_night": (NIGHT, (0, 1, 0, 0), (0, 0, 0, 0)),
    "rain_night": (NIGHT, (0.8, 0, 0, 0), (0, 0.6, 0, 0)),
    "snow_night": (NIGHT, (0, 0, 0.7, 0), (0, 0.5, 0, 0)),
}
# Two shapes, so that little is cropped from either a low or a tall widget. Two pixels per dp.
SHAPES = {"wide": (880, 400), "tall": (720, 720)}

PAGE = """<pre id=out></pre><script>
const [source, jobs] = %s;
const result = {};
const canvas = document.createElement('canvas');
const gl = canvas.getContext('webgl2', {preserveDrawingBuffer: true, alpha: false});
const program = gl.createProgram();
for (const [type, text] of [[gl.VERTEX_SHADER, '#version 300 es\\nin vec2 a; void main(){gl_Position=vec4(a,0,1);}'], [gl.FRAGMENT_SHADER, source]]) {
  const shader = gl.createShader(type);
  gl.shaderSource(shader, text); gl.compileShader(shader);
  if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) result.error = gl.getShaderInfoLog(shader);
  gl.attachShader(program, shader);
}
gl.linkProgram(program); gl.useProgram(program);
gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1,-1,3,-1,-1,3]), gl.STATIC_DRAW);
const a = gl.getAttribLocation(program, 'a');
gl.enableVertexAttribArray(a); gl.vertexAttribPointer(a, 2, gl.FLOAT, false, 0, 0);
const at = name => gl.getUniformLocation(program, name);
for (const job of jobs) {
  [canvas.width, canvas.height] = job.size;
  gl.viewport(0, 0, ...job.size);
  gl.uniform2f(at('uSize'), ...job.size); gl.uniform1f(at('uDp'), 2); gl.uniform1f(at('uTime'), 20);
  gl.uniform4f(at('uTop'), ...job.top); gl.uniform4f(at('uBottom'), ...job.bottom);
  gl.uniform4f(at('uWeather'), ...job.weather); gl.uniform4f(at('uAir'), ...job.air);
  gl.drawArrays(gl.TRIANGLES, 0, 3);
  result[job.name] = canvas.toDataURL('image/webp', 0.94).split(',')[1];
}
document.getElementById('out').textContent = JSON.stringify(result);
</script>"""


def glsl(kotlin: str) -> str:
    body = re.search(r'"""(.*)"""', kotlin, re.S).group(1).replace("layout(color) uniform", "uniform")
    body = body.replace("half4 main(float2 coord)", "vec4 shade(vec2 coord)")
    # The sun moves to the corner and stays dim, because the widget has buttons there.
    body, moved = re.subn(r"SUN = float2\([^)]*\)", "SUN = float2(1.0, 0.0)", body)
    body, dimmed = re.subn(r"float nearSun = [^;]*;", "float nearSun = 0.0;", body)
    if (moved, dimmed) != (1, 1):
        sys.exit("WeatherShader.kt has changed: update the sun replacements in this script")
    for size in "234":
        body = re.sub(rf"\b(float|half){size}\b", f"vec{size}", body)
    return ("#version 300 es\nprecision highp float;\nout vec4 result;\n" + body +
            "\nvoid main() { result = shade(vec2(gl_FragCoord.x, uSize.y - gl_FragCoord.y)); }")


def rgba(color: str):
    return [int(color[i:i + 2], 16) / 255 for i in (0, 2, 4)] + [1]


def main():
    jobs = [
        dict(name=f"widget_glass_{name}_{shape}", size=size, top=rgba(colors[0]), bottom=rgba(colors[1]),
             weather=weather, air=air)
        for name, (colors, weather, air) in PICTURES.items() for shape, size in SHAPES.items()
    ]
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as folder:
        page = pathlib.Path(folder) / "page.html"
        page.write_text(PAGE % json.dumps([glsl(SOURCE.read_text(encoding="utf-8")), jobs]), encoding="utf-8")
        dom = subprocess.run(
            [sys.argv[1], "--headless=new", "--use-angle=swiftshader", "--enable-unsafe-swiftshader",
             f"--user-data-dir={folder}/profile", "--virtual-time-budget=1000", "--dump-dom", page.as_uri()],
            capture_output=True, encoding="utf-8", timeout=100).stdout
    pictures = json.loads(re.search(r"<pre id=\"out\">(.*?)</pre>", dom, re.S).group(1))
    if "error" in pictures:
        sys.exit(pictures["error"])
    OUTPUT.mkdir(exist_ok=True)
    for name, data in pictures.items():
        (OUTPUT / f"{name}.webp").write_bytes(base64.b64decode(data))
        print(name, len(data) * 3 // 4 // 1024, "KB")


main()
