// Common Slang and SM 5.0 source. Four per-instance vectors and a generated triangle strip.
cbuffer FrameUniforms : register(b0) {
    float4 u;
    float2 viewportSize;
    float2 pad;
};
Texture2D<float4> texture0 : register(t0);
Texture2D<float4> texture1 : register(t1);
Texture2D<float4> backdrop : register(t2);
SamplerState sampler0 : register(s0);
SamplerState sampler1 : register(s1);

struct Instance {
    float4 box : LANE0;
    float4 shape : LANE1;
    float4 paint : LANE2;
    float4 extra : LANE3;
};
struct Vertex {
    float4 position : SV_Position;
    nointerpolation float4 box : TEXCOORD0;
    nointerpolation float4 shape : TEXCOORD1;
    nointerpolation float4 paint : TEXCOORD2;
    nointerpolation float4 extra : TEXCOORD3;
    float2 uv : TEXCOORD4;
};

float2 corner(uint id) {
    return float2(id & 1u, id >> 1u);
}

Vertex projectVertex(Instance a, float2 p, float2 q) {
    Vertex v;
    float2 ndc = (p - u.xy) * float2(2, -2) / viewportSize + float2(-1, 1);
    v.position = float4(ndc, 0, 1);
    v.box = a.box;
    v.shape = a.shape;
    v.paint = a.paint;
    v.extra = a.extra;
    v.uv = lerp(a.shape.xy, a.shape.zw, q);
    return v;
}

float4 evaluatePaint(float4 paint, uint flags, float rowV, float2 p) {
    if ((flags & 6u) == 0u) return paint;
    float2 d = paint.zw - paint.xy;
    float t = (flags & 2u) != 0u ? dot(p - paint.xy, d) / max(dot(d, d), 1e-12)
                                : length((p - paint.xy) / max(paint.zw, 1e-6));
    if ((flags & 8u) != 0u) t = frac(t);
    else if ((flags & 16u) != 0u) t = 1 - abs(frac(t * 0.5) * 2 - 1);
    return texture1.SampleLevel(sampler1, float2((saturate(t) * 255 + 0.5) / 256, rowV), 0);
}

float boxDistance(float2 p, float2 size, float4 r) {
    float2 b = size - p;
    if (p.x < r.x && p.y < r.x) return length(p - r.x) - r.x;
    if (b.x < r.y && p.y < r.y) return length(float2(b.x, p.y) - r.y) - r.y;
    if (b.x < r.z && b.y < r.z) return length(b - r.z) - r.z;
    if (p.x < r.w && b.y < r.w) return length(float2(p.x, b.y) - r.w) - r.w;
    return -min(min(p.x, p.y), min(b.x, b.y));
}

float edgeInset(float r, float y) {
    return y >= r ? 0 : r - sqrt(max(0, y * (2 * r - y)));
}

float2 spanAt(float v, float2 size, float4 r) {
    float y = size.y - v;
    return float2(edgeInset(r.x, v) + edgeInset(r.w, y), size.x - edgeInset(r.y, v) - edgeInset(r.z, y));
}

float boxCoverage(float2 p, float2 size, float4 r, float d) {
    if (d >= 0.707107) return 0;
    if (d <= -0.707107) return 1;
    float lo = max(0, p.y - 0.5), hi = min(size.y, p.y + 0.5);
    if (lo >= hi) return 0;
    float l = p.x - 0.5, h = p.x + 0.5;
    if ((lo >= max(r.x, r.y) && size.y - hi >= max(r.w, r.z)) ||
        (l >= max(r.x, r.w) && size.x - h >= max(r.y, r.z)))
        return saturate((min(size.x, h) - max(0, l)) * (hi - lo));
    float sum = 0;
    [loop] for (int i = 0; i < 16; i++) {
        float2 span = spanAt(lerp(lo, hi, (i + 0.5) / 16), size, r);
        sum += max(0, min(h, span.y) - max(l, span.x));
    }
    return saturate(sum * (hi - lo) / 16);
}

Vertex vs_sdf_box(Instance a, uint id : SV_VertexID) {
    float margin = 1 + 0.5 * a.extra.x;
    float2 q = corner(id);
    return projectVertex(a, a.box.xy - margin + q * (a.box.zw + 2 * margin), q);
}

float4 ps_sdf_box(Vertex v) : SV_Target {
    float2 p = v.position.xy + u.xy;
    float2 local = p - v.box.xy;
    uint flags = uint(v.extra.z);
    float d = boxDistance(local, v.box.zw, v.shape);
    float alpha = (flags & 1u) != 0u ? saturate(0.5 - abs(d) + v.extra.x * 0.5)
                                    : boxCoverage(local, v.box.zw, v.shape, d);
    if (alpha <= 0) discard;
    return alpha * evaluatePaint(v.paint, flags, v.extra.y, p);
}

float cdf(float x) {
    if (x >= 5) return 1;
    if (x <= -5) return 0;
    float t = abs(x) * 0.707106781;
    float v = 1 + t * (0.278393 + t * (0.230389 + t * (0.000972 + t * 0.078108)));
    float tail = 0.5 / (v * v * v * v);
    return x < 0 ? tail : 1 - tail;
}

float blurred(float2 p, float2 size, float4 r, float sigma) {
    if (min(size.x, size.y) <= 0) return 0;
    float d = boxDistance(p, size, r);
    if (sigma == 0) return saturate(0.5 - d);
    if (d >= 4 * sigma) return 0;
    if (d <= -4 * sigma) return 1;
    float lo = max(0, p.y - 4 * sigma), hi = min(size.y, p.y + 4 * sigma);
    if ((lo >= max(r.x, r.y) && size.y - hi >= max(r.w, r.z)) ||
        (p.x >= max(r.x, r.w) + 4 * sigma && size.x - p.x >= max(r.y, r.z) + 4 * sigma)) {
        return saturate((cdf((size.y - p.y) / sigma) - cdf(-p.y / sigma)) *
                        (cdf((size.x - p.x) / sigma) - cdf(-p.x / sigma)));
    }
    float sum = 0, prev = cdf((lo - p.y) / sigma);
    [loop] for (int i = 0; i < 8; i++) {
        float2 span = spanAt(lerp(lo, hi, (i + 0.5) / 8), size, r);
        float next = cdf((lerp(lo, hi, (i + 1.0) / 8) - p.y) / sigma);
        sum += (next - prev) * (cdf((span.y - p.x) / sigma) - cdf((span.x - p.x) / sigma));
        prev = next;
    }
    return saturate(sum);
}

Vertex vs_sdf_shadow(Instance a, uint id : SV_VertexID) {
    bool inset = (asuint(a.paint.z) & 0x80000000u) != 0u;
    float margin = inset ? 1 : 1 + max(0, a.paint.w) + 3 * abs(a.paint.z);
    float2 q = corner(id);
    float2 origin = inset ? a.box.xy : a.box.xy + a.paint.xy;
    return projectVertex(a, origin - margin + q * (a.box.zw + 2 * margin), q);
}

float4 ps_sdf_shadow(Vertex v) : SV_Target {
    bool inset = (asuint(v.paint.z) & 0x80000000u) != 0u;
    float2 local = v.position.xy + u.xy - v.box.xy;
    float alpha = boxCoverage(local, v.box.zw, v.shape, boxDistance(local, v.box.zw, v.shape));
    float spread = inset ? -v.paint.w : v.paint.w;
    float2 size = v.box.zw + 2 * spread;
    float4 r = clamp(v.shape + spread, 0, max(0, min(size.x, size.y) * 0.5));
    float a = blurred(local - v.paint.xy + spread, size, r, abs(v.paint.z) * 0.5);
    return v.extra * (inset ? (1 - a) * alpha : a * (1 - alpha));
}

Vertex vs_sparse_strip(Instance a, uint id : SV_VertexID) {
    float2 q = corner(id);
    return projectVertex(a, lerp(a.box.xy, a.box.zw, q), q);
}

float glyphCoverage(float alpha, float4 paint, float ppem) {
    if (ppem <= 0) return alpha;
    float l = dot(paint.rgb, float3(0.2126, 0.7152, 0.0722)) / max(1e-8, paint.a);
    float strength = 0.32 * saturate((l - 0.35) / 0.65) * saturate((48 - ppem) / 32);
    return alpha + strength * alpha * (1 - alpha);
}

float4 ps_sparse_strip(Vertex v) : SV_Target {
    float2 p = v.position.xy + u.xy;
    uint2 cell = uint2(floor(p)) - uint2(v.box.xy);
    uint pitch = uint(v.shape.y), width = uint(v.shape.z);
    uint idx = uint(v.shape.x) + cell.y * pitch + (pitch == 1u ? 0u : cell.x);
    float alpha = texture0.Load(int3(idx % width, idx / width, 0)).r;
    float4 paint = evaluatePaint(v.paint, uint(v.shape.w), v.extra.x, p);
    return glyphCoverage(alpha, paint, v.extra.y) * paint;
}

Vertex imageVertex(Instance a, uint id) {
    float2 q = corner(id);
    // Include partial edge pixels without shifting the source texel grid.
    float2 p = a.box.xy + q * a.box.zw + q.yx * a.extra.zw;
    if (all(a.extra.zw == 0) && all(a.box.zw != 0)) {
        float2 edge = lerp(floor(p), ceil(p), step(0, (q - 0.5) * a.box.zw));
        q = (edge - a.box.xy) / a.box.zw;
        p = edge;
    }
    return projectVertex(a, p, q);
}

Vertex vs_image_quad(Instance a, uint id : SV_VertexID) { return imageVertex(a, id); }
Vertex vs_glyph_quad(Instance a, uint id : SV_VertexID) { return imageVertex(a, id); }

float2 dimensions() {
    uint w, h;
    texture0.GetDimensions(w, h);
    return float2(w, h);
}

float2 safeUV(Vertex v, float2 uv, float2 size) {
    float2 mid = (v.shape.xy + v.shape.zw) * 0.5;
    float2 extent = max(0, abs(v.shape.zw - v.shape.xy) * 0.5 - 0.5 / size);
    return clamp(uv, mid - extent, mid + extent);
}

// u.w bits select bilinear filtering (1), linear storage (2) and glyph coverage (4).
float4 imageTap(int2 texel, bool straight) {
    float4 c = texture0.Load(int3(texel, 0));
    if (u.w >= 2) return straight ? float4(c.rgb * c.a, c.a) : c;
    float3 rgb = straight ? c.rgb : saturate(c.rgb / max(c.a, 1e-8));
    float3 decoded = lerp(rgb / 12.92, pow(abs((rgb + 0.055) / 1.055), 2.4), step(0.04045, rgb));
    return float4(decoded * c.a, c.a);
}

float4 sampleImage(Vertex v) {
    bool straight = (uint(v.extra.y) & 1u) != 0u;
    float2 size = dimensions();
    float2 p = safeUV(v, v.uv, size) * size;
    float4 tint = v.paint * v.extra.x;
    float4 result = 0;
    if ((uint(u.w) & 1u) == 0u) {
        result = imageTap(int2(p), straight);
    } else {
        p -= 0.5;
        int2 a = int2(floor(p)), b = int2(ceil(p));
        float2 f = frac(p);
        result = lerp(lerp(imageTap(a, straight), imageTap(int2(b.x, a.y), straight), f.x),
                      lerp(imageTap(int2(a.x, b.y), straight), imageTap(b, straight), f.x), f.y);
    }
    return result * tint;
}

float imageCoverage(Vertex v) {
    if (any(v.extra.zw != 0)) return 1;
    float2 p = v.position.xy + u.xy;
    float2 end = v.box.xy + v.box.zw;
    float2 area = saturate(min(p + 0.5, max(v.box.xy, end)) - max(p - 0.5, min(v.box.xy, end)));
    return area.x * area.y;
}

float4 ps_image_quad(Vertex v) : SV_Target {
    return sampleImage(v) * imageCoverage(v);
}

float4 ps_glyph_quad(Vertex v) : SV_Target {
    if (u.w < 4) return sampleImage(v) * imageCoverage(v);
    float alpha = texture0.SampleLevel(sampler0, safeUV(v, v.uv, dimensions()), 0).r;
    return glyphCoverage(alpha, v.paint, abs(v.box.w)) * v.paint * v.extra.x * imageCoverage(v);
}

Vertex vs_layer_composite(Instance a, uint id : SV_VertexID) {
    float2 q = corner(id);
    return projectVertex(a, a.box.xy + q * a.box.zw, q);
}
Vertex vs_kawase_blur(Instance a, uint id : SV_VertexID) {
    float2 q = corner(id);
    return projectVertex(a, a.box.xy + q * a.box.zw, q);
}

// Advanced separable blends use a snapshot of the destination, with fixed-function blending disabled.
float4 ps_layer_composite(Vertex v) : SV_Target {
    if (u.z == -1) return float4(0, 0, 0, v.paint.x);
    float4 s = texture0.SampleLevel(sampler0, v.uv, 0) * v.paint.x;
    if ((uint(v.paint.w) & 1u) != 0u) s *= texture1.SampleLevel(sampler1, v.uv, 0).a;
    if (u.z == 0) return s;
    float4 d = backdrop.Load(int3(int2(v.position.xy), 0));
    float3 product = s.rgb * d.rgb;
    float3 a = s.rgb * d.a, b = d.rgb * s.a;
    float3 overlap = product;
    if (u.z == 2) overlap = lerp(2 * product, 2 * (a + b - product) - s.a * d.a, step(d.a, 2 * d.rgb));
    if (u.z == 3) overlap = min(a, b);
    if (u.z == 4) overlap = max(a, b);
    return float4(s.rgb * (1 - d.a) + d.rgb * (1 - s.a) + overlap, s.a + d.a * (1 - s.a));
}

float4 blurTap(Vertex v, float2 delta, float2 size) {
    return texture0.SampleLevel(sampler0, safeUV(v, v.uv + delta, size), 0);
}

float4 ps_kawase_blur(Vertex v) : SV_Target {
    float2 d = v.paint.yz, size = dimensions();
    float2 e = float2(-d.x, d.y);
    return (4 * blurTap(v, 0, size) + blurTap(v, d, size) + blurTap(v, -d, size)
            + blurTap(v, e, size) + blurTap(v, -e, size)) * (v.paint.x / 8);
}
