package com.example.wuwidget.cover

/**
 * AGSL for [WeatherBackground], in one pass. Drops are lenses: they show the scene behind them upside down, which is
 * what makes them look like water. Sizes are in dp. The last step limits brightness, so white text stays readable.
 */
internal const val WEATHER_SHADER = """
uniform float2 uSize;
uniform float uDp;
uniform float uTime;
layout(color) uniform half4 uTop;
layout(color) uniform half4 uBottom;
uniform float4 uWeather; // rain, fog, snow, sun
uniform float4 uAir;     // stars, clouds, wind, lightning

const float2 SUN = float2(0.93, 0.16);

float hash(float2 p) {
    float3 q = fract(float3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float2 hash2(float2 p) {
    return float2(hash(p), hash(p + 71.7));
}

float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash(i), hash(i + float2(1.0, 0.0)), f.x),
        mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), f.x),
        f.y);
}

float fbm(float2 p) {
    return noise(p) * 0.55 + noise(p * 2.1 + 9.2) * 0.3 + noise(p * 4.3 + 3.7) * 0.15;
}

// Out of focus sky behind the glass. uv goes from 0 to 1.
float3 scene(float2 uv) {
    float3 color = mix(float3(uTop.rgb), float3(uBottom.rgb), clamp((uv.x + uv.y) * 0.5, 0.0, 1.0));
    float aspect = uSize.y / uSize.x;
    if (uAir.y > 0.0) {
        float drift = uTime * mix(0.012, 0.09, uAir.z);
        float cloud = fbm(float2(uv.x * 2.2 - drift, uv.y * aspect * 3.4));
        color += (cloud - 0.45) * 0.24 * uAir.y;
        color = mix(color, float3(0.72, 0.80, 0.90), smoothstep(0.50, 0.85, cloud) * 0.45 * uAir.y);
    }
    if (uWeather.x > 0.0) {
        // Blurred lights give the drops something to bend.
        for (int i = 0; i < 5; i++) {
            float n = float(i);
            float2 at = float2(hash(float2(n, 3.1)), 0.15 + 0.8 * hash(float2(n, 8.4)));
            float d = length((uv - at) * float2(1.0, aspect));
            color += float3(0.30, 0.34, 0.36) * exp(-d * d * 42.0) * 0.38;
        }
    }
    if (uWeather.w > 0.0) {
        float2 toSun = (uv - SUN) * float2(1.0, aspect);
        float d = length(toSun);
        // Noise along a circle, so the rays have no seam.
        float2 ray = toSun / max(d, 0.001);
        float rays = noise(ray * 3.5 + 7.0 + uTime * 0.05) * noise(ray * 8.0 + 21.0 - uTime * 0.07);
        float warm = 0.75 * exp(-d * 7.0) + 0.65 * rays * exp(-d * 2.0) + 0.16 * exp(-d * 1.6);
        color = mix(color, float3(1.0, 0.86, 0.62), clamp(warm * uWeather.w, 0.0, 0.85));
    }
    return color;
}

// Result: xy is the direction from the drop's centre (-1..1), z is coverage, w is how much condensation was wiped.
float4 stillDrops(float2 p, float cell, float amount, float maxRadius) {
    float2 id = floor(p / cell);
    float seed = hash(id);
    if (seed > amount) return float4(0.0);
    float2 center = (id + 0.3 + 0.4 * hash2(id + 5.3)) * cell;
    // Drops grow slowly, then dry or run away.
    float life = fract(uTime * 0.035 + hash(id + 19.1));
    float radius = maxRadius * (0.35 + 0.65 * hash(id + 2.7)) * smoothstep(0.0, 0.5, life) * smoothstep(1.0, 0.92, life);
    if (radius < 0.3) return float4(0.0);
    float2 n = (p - center + (noise(p * 0.35) - 0.5) * radius * 0.5) / radius;
    float cover = smoothstep(1.0, 0.86, length(n));
    return float4(n, cover, cover);
}

float4 runningDrops(float2 p, float2 cell, float speed, float amount) {
    float column = floor(p.x / cell.x);
    float shift = uTime * speed * (0.6 + 0.8 * hash(float2(column, 1.7))) + hash(float2(column, 6.1)) * cell.y;
    float row = floor((p.y - shift) / cell.y);
    float2 id = float2(column, row);
    if (hash(id + 31.0) > amount) return float4(0.0);
    float phase = hash(id + 12.0) * 6.283;
    // Drops stick, then slide on.
    float headY = (0.72 + 0.16 * sin(uTime * 0.7 + phase)) * cell.y;
    float localY = p.y - shift - row * cell.y;
    float middle = (column + 0.5 + 0.22 * sin(phase)) * cell.x;
    float pathX = middle + sin(p.y * 0.045 + phase) * 3.0 + sin(p.y * 0.11) * 1.2;
    float radius = 4.2 + 3.2 * hash(id + 44.0);

    float2 d = float2(p.x - pathX, localY - headY);
    float2 n = d / radius;
    n.y *= d.y < 0.0 ? 0.62 : 1.0; // longer at the top
    n.x *= 1.0 + 0.25 * smoothstep(0.0, -1.2, n.y);
    float head = smoothstep(1.0, 0.88, length(n));

    float along = clamp(localY / headY, 0.0, 1.0);
    float above = step(localY, headY) * smoothstep(0.0, 0.35, along);
    float wiped = above * smoothstep(radius * 0.85, radius * 0.45, abs(d.x));

    // Beads left on the trail stay where they are while the drop moves on.
    float bead = 9.0;
    float beadRow = floor(p.y / bead);
    float beadRadius = radius * 0.42 * (0.4 + 0.6 * hash(float2(column, beadRow))) * above * along;
    float2 b = float2(p.x - pathX, p.y - (beadRow + 0.5) * bead) / max(beadRadius, 0.01);
    float beads = step(0.4, beadRadius) * smoothstep(1.0, 0.8, length(b));

    return head > beads ? float4(n, head, max(head, wiped)) : float4(b, beads, max(beads, wiped));
}

float4 pick(float4 a, float4 b) {
    float4 top = a.z >= b.z ? a : b;
    return float4(top.xyz, max(a.w, b.w));
}

float3 water(float3 base, float2 uv, float4 drop) {
    float r = min(length(drop.xy), 1.0);
    // The rim bends light the most.
    float3 color = scene(uv - drop.xy * (0.10 + 0.16 * r * r));
    color *= mix(1.12, 0.62, smoothstep(0.55, 1.0, r) * (0.65 - 0.35 * drop.y));
    color += 0.16 * smoothstep(0.35, 0.95, drop.y) * smoothstep(1.0, 0.7, r);
    color += 0.55 * smoothstep(0.30, 0.10, length(drop.xy - float2(-0.35, -0.42)));
    return mix(base, color, drop.z);
}

half4 main(float2 coord) {
    float2 uv = coord / uSize;
    float2 p = coord / uDp;
    float rain = uWeather.x;
    float fog = uWeather.y;
    float snow = uWeather.z;
    float3 color = scene(uv);

    if (uAir.x > 0.0) {
        float2 id = floor(p / 26.0);
        float2 center = (id + 0.15 + 0.7 * hash2(id)) * 26.0;
        float twinkle = 0.55 + 0.45 * sin(uTime * (0.5 + hash(id + 3.0)) + hash(id) * 6.283);
        float star = smoothstep(1.3, 0.2, length(p - center)) * step(hash(id + 8.0), 0.45);
        color += float3(0.75, 0.82, 1.0) * star * twinkle * uAir.x * (1.0 - uv.y * 0.6);
    }

    if (uWeather.w > 0.0) {
        // Lens ghosts lie on the line from the sun through the middle of the glass and sway a little.
        float2 aspect = float2(1.0, uSize.y / uSize.x);
        float2 axis = float2(0.5 + 0.03 * sin(uTime * 0.23), 0.5 + 0.02 * cos(uTime * 0.19)) - SUN;
        for (int i = 0; i < 4; i++) {
            float n = float(i);
            float radius = 0.035 + 0.05 * hash(float2(n, 2.0));
            float d = length((uv - SUN - axis * (0.55 + 0.42 * n)) * aspect) / radius;
            float ghost = smoothstep(1.0, 0.9, d) * (0.35 + 0.65 * smoothstep(0.4, 1.0, d));
            color += mix(float3(1.0, 0.75, 0.45), float3(0.45, 0.85, 1.0), hash(float2(n, 5.0))) * ghost * 0.09 * uWeather.w;
        }
    }

    if (uAir.w > 0.0) {
        // One soft glow now and then; quick bright flashes are unsafe for some people.
        float slot = floor(uTime / 9.0);
        float t = uTime - slot * 9.0 - 2.0 - 4.0 * hash(float2(slot, 1.0));
        float glow = smoothstep(0.0, 0.25, t) * exp(-max(t, 0.0) * 1.8);
        float d = length((uv - float2(hash(float2(slot, 7.0)), 0.05)) * float2(1.0, 1.4));
        color += float3(0.55, 0.60, 0.85) * glow * exp(-d * 2.6) * uAir.w;
    }

    if (rain > 0.0) {
        float4 drop = stillDrops(p, 13.0, 0.25 + 0.35 * rain, 3.0);
        drop = pick(drop, stillDrops(p + 40.0, 34.0, 0.25 + 0.45 * rain, 7.5));
        float4 run = runningDrops(p, float2(46.0, 190.0), 26.0 + 30.0 * rain, 0.35 + 0.55 * rain);
        // A running drop takes the still ones on its way with it.
        drop *= 1.0 - run.w;
        // Light condensation makes the tracks of the running drops visible.
        color = mix(color, float3(0.62, 0.69, 0.76), 0.13 * rain * (1.0 - run.w));
        color = water(color, uv, pick(run, drop));
    }

    if (fog > 0.0) {
        float4 run = runningDrops(p, float2(88.0, 300.0), 7.0, 0.5);
        float patches = fbm(p * 0.012 + float2(uTime * 0.01, 0.0));
        float grain = noise(p * 1.6) * 0.5 + noise(p * 3.7) * 0.5;
        float mist = fog * (0.04 + 0.72 * smoothstep(0.2, 0.85, patches) + 0.10 * (grain - 0.5)) * (1.0 - 0.75 * run.w);
        color = mix(color, float3(0.66, 0.72, 0.78), mist);
        // Tilted grids of different sizes, so the dew does not line up.
        float2 tilted = float2(p.x * 0.88 - p.y * 0.47, p.x * 0.47 + p.y * 0.88);
        float4 dew = pick(stillDrops(tilted, 9.0, 0.45, 1.6), stillDrops(tilted.yx + 50.0, 23.0, 0.4, 3.4));
        dew *= 1.0 - run.w;
        color = water(color, uv, pick(run, dew));
    }

    if (snow > 0.0) {
        for (int i = 0; i < 4; i++) {
            float n = float(i);
            float cell = 26.0 + 16.0 * n;
            float2 q = p + float2(sin(uTime * 0.35 + n * 2.0) * 9.0 + n * 37.0, -uTime * (12.0 + 9.0 * n));
            float2 id = floor(q / cell);
            float2 center = (id + 0.25 + 0.5 * hash2(id + n * 13.0)) * cell;
            float radius = (1.0 + 0.9 * n) * (0.6 + 0.6 * hash(id + 4.0));
            // Near flakes are larger and out of focus.
            float flake = smoothstep(radius, radius * mix(0.5, 0.05, n / 3.0), length(q - center));
            color += flake * step(hash(id + 21.0), 0.35 + 0.5 * snow) * mix(0.55, 0.26, n / 3.0);
        }
        float2 edge = min(uv, 1.0 - uv) * uSize / uDp;
        float frost = smoothstep(46.0, 0.0, min(edge.x, edge.y) + 44.0 * fbm(p * 0.09));
        color = mix(color, float3(0.72, 0.82, 0.92), frost * 0.45 * snow);
    }

    // Small highlights may be brighter; large areas stay dark enough for white text.
    float light = dot(color, float3(0.2126, 0.7152, 0.0722));
    float limited = mix(1.0, 0.42 / max(light, 0.001), smoothstep(0.36, 0.54, light) * 0.95);
    // Only the sun picture is there, no text.
    float nearSun = uWeather.w * smoothstep(0.15, 0.05, length((uv - SUN) * float2(1.0, uSize.y / uSize.x)));
    color *= mix(limited, 1.0, nearSun);
    return half4(half3(clamp(color, 0.0, 1.0)), 1.0);
}
"""
