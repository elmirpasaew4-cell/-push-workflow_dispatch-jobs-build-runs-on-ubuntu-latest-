package app.island.glass

import org.intellij.lang.annotations.Language

/**
 * Коллекция AGSL RuntimeShader (Android 13+, minSdk 33) для настоящего жидкого стекла:
 * 1. LiquidTouchDentAgsl — вмятина под пальцем, капиллярная волна от точки касания,
 *    RGB-дисперсия на гребне волны, Френель-кромка и подвижный блик от пальца и гироскопа.
 *    Центр остаётся кристально чистым без белой плёнки.
 * 2. SmoothMinMetaballBackdropAgsl — слияние капель через полиномиальный smooth min (smin)
 *    с преломлением фона, RGB-дисперсией, Френелем и бликом гироскопа.
 * 3. SmoothMinMetaballStandaloneAgsl — автономный рендер стеклянных капель через smin
 *    (для сплеша, перемычки меню, капель лайка, лоадера, стекающей капли ошибки).
 * 4. FluidAlbumBackgroundAgsl — текучий фон из 4 цветов обложки + пульс от баса + каустика.
 * 5. LiquidVolumeCapsuleAgsl — жидкость внутри капсулы громкости с живой волной и мениском.
 * 6. IslandOverlayMetaballAgsl — системный динамический остров с smin-перемычкой и Френелем.
 */
object LiquidGlassShaders {

    /**
     * Шейдер вмятины под пальцем + волны от точки касания + Френеля + блика.
     * Встраивается в BackdropEffectScope сразу после `lens(...)`.
     */
    @Language("AGSL")
    const val LiquidTouchDentAgsl: String = """
uniform shader content;
uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float2 touchPos;
uniform float dentStrength;
uniform float2 rippleOrigin;
uniform float rippleProgress;
uniform float rippleAmp;
uniform float2 gyroTilt;
uniform float fresnelStrength;

float radiusAt(float2 p, float4 r) {
    if (p.x >= 0.0) {
        return p.y <= 0.0 ? r.y : r.z;
    } else {
        return p.y <= 0.0 ? r.x : r.w;
    }
}

float sdRoundRect(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - (halfSize - float2(r));
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 coord) {
    float2 local = coord + offset;
    float2 halfSize = max(size * 0.5, float2(1.0));
    float2 centered = local - halfSize;
    float r = radiusAt(centered, cornerRadii);
    float sd = sdRoundRect(centered, halfSize, r);

    // Смещение от вмятины под пальцем (линзовое искривление вокруг touchPos)
    float2 toTouch = local - touchPos;
    float distTouch = length(toTouch);
    float dentRadius = max(min(size.x, size.y) * 0.62, 54.0);
    float normTouch = distTouch / dentRadius;
    float dentProfile = exp(-normTouch * normTouch * 2.6);
    float2 touchDir = distTouch > 0.001 ? toTouch / distTouch : float2(0.0);
    float2 dentShift = touchDir * (dentProfile * normTouch * dentStrength * 26.0);

    // Расширяющаяся капиллярная волна от точки касания
    float2 toRipple = local - rippleOrigin;
    float distRipple = length(toRipple);
    float maxR = length(size) * 0.95;
    float waveFront = rippleProgress * maxR;
    float waveBand = exp(-pow((distRipple - waveFront) / 26.0, 2.0));
    float waveOsc = sin((distRipple - waveFront) * 0.24) * waveBand * rippleAmp * (1.0 - rippleProgress * 0.72);
    float2 rippleDir = distRipple > 0.001 ? toRipple / distRipple : float2(0.0);
    float2 rippleShift = rippleDir * (waveOsc * 14.0);

    float2 totalShift = dentShift + rippleShift;
    float dispScale = 1.0 + abs(waveOsc) * 1.4 + dentStrength * dentProfile * 0.9;

    // Тонкая RGB-дисперсия на градиенте вмятины и гребне волны; центр кристально чистый
    half4 cR = content.eval(coord + totalShift * (1.0 + 0.14 * dispScale));
    half4 cG = content.eval(coord + totalShift);
    half4 cB = content.eval(coord + totalShift * (1.0 - 0.14 * dispScale));
    half4 base = half4(cR.r, cG.g, cB.b, cG.a);

    // Оптическая кромка Френеля — ярче на краях, нулевая в центре (без белой плёнки!)
    float edgeDist = max(-sd, 0.0);
    float rimWidth = clamp(min(size.x, size.y) * 0.16, 4.0, 18.0);
    float fresnel = pow(clamp(1.0 - edgeDist / rimWidth, 0.0, 1.0), 3.4);

    // Направление света от гироскопа + смещение к пальцу при касании
    float2 lightDir = normalize(gyroTilt + float2(0.001, -0.45));
    float2 normCenter = length(centered) > 0.001 ? normalize(centered) : float2(0.0, -1.0);
    float directionalRim = pow(clamp(dot(normCenter, lightDir) * 0.5 + 0.5, 0.0, 1.0), 2.2);

    // Острый точечный блик, следующий за пальцем и гироскопом
    float fingerGlint = exp(-normTouch * normTouch * 5.2) * dentStrength * 0.26;
    float waveGlint = max(waveOsc, 0.0) * 0.22;

    float specular = fresnel * (0.14 + 0.36 * directionalRim) * fresnelStrength + fingerGlint + waveGlint;

    // Лёгкая радужная дисперсия на самой кромке Френеля
    half3 rimTint = half3(
        specular * (1.0 + 0.18 * fresnel),
        specular,
        specular * (1.0 + 0.24 * fresnel * (1.0 - directionalRim))
    );

    base.rgb = clamp(base.rgb + rimTint, 0.0, 1.0);
    return base;
}
"""

    /**
     * Слияние до 6 капель через полиномиальный smooth min (smin) поверх реального Backdrop.
     * Используется в BackdropEffectScope (через RenderEffect.createRuntimeShaderEffect).
     */
    @Language("AGSL")
    const val SmoothMinMetaballBackdropAgsl: String = """
uniform shader content;
uniform float2 size;
uniform float2 offset;
uniform float4 d0;
uniform float4 d1;
uniform float4 d2;
uniform float4 d3;
uniform float4 d4;
uniform float4 d5;
uniform float smoothK;
uniform float2 gyroTilt;
uniform float refractionPower;
uniform float dispersion;

float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / max(k, 0.001), 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

float sdCircle(float2 p, float4 drop) {
    if (drop.z <= 0.5) return 1e5;
    // drop.w кодирует вытягивание по вертикали (1.0 = круг)
    float stretchY = max(drop.w, 0.35);
    float2 q = (p - drop.xy);
    q.y /= stretchY;
    return length(q) - drop.z;
}

float mapField(float2 p) {
    float d = sdCircle(p, d0);
    d = smin(d, sdCircle(p, d1), smoothK);
    d = smin(d, sdCircle(p, d2), smoothK);
    d = smin(d, sdCircle(p, d3), smoothK);
    d = smin(d, sdCircle(p, d4), smoothK);
    d = smin(d, sdCircle(p, d5), smoothK);
    return d;
}

half4 main(float2 coord) {
    float2 p = coord + offset;
    float sd = mapField(p);
    // Мягкая тень снаружи капли
    if (sd > 0.0) {
        float shadow = exp(-sd * 0.09) * 0.24;
        return half4(0.0, 0.0, 0.0, shadow);
    }

    // Градиент SDF для вычисления нормали выпуклой стеклянной капли
    float eps = 1.5;
    float gx = mapField(p + float2(eps, 0.0)) - mapField(p - float2(eps, 0.0));
    float gy = mapField(p + float2(0.0, eps)) - mapField(p - float2(0.0, eps));
    float2 g = float2(gx, gy);
    float gLen = max(length(g), 0.0001);
    float2 normal2D = g / gLen;

    float depth = clamp(-sd / max(smoothK * 1.15, 18.0), 0.0, 1.0);
    float edgeCurve = pow(1.0 - depth, 1.65);
    float2 shift = normal2D * (edgeCurve * refractionPower);

    // Рефракция фона + RGB дисперсия у краёв, чистый центр
    half4 rCol = content.eval(coord - shift * (1.0 + dispersion));
    half4 gCol = content.eval(coord - shift);
    half4 bCol = content.eval(coord - shift * (1.0 - dispersion));
    half3 refracted = half3(rCol.r, gCol.g, bCol.b);

    // 3D-нормаль капли для Френеля и блика от гироскопа
    float nz = sqrt(max(1.0 - edgeCurve * edgeCurve * 0.85, 0.08));
    float3 N = normalize(float3(normal2D * edgeCurve, nz));
    float3 L = normalize(float3(gyroTilt.x * 0.85 + 0.25, gyroTilt.y * 0.85 - 0.55, 0.78));
    float3 V = float3(0.0, 0.0, 1.0);
    float3 H = normalize(L + V);

    float fresnel = pow(1.0 - max(dot(N, V), 0.0), 3.2);
    float spec = pow(max(dot(N, H), 0.0), 34.0) * 0.85;
    float rimLine = smoothstep(3.0, 0.0, -sd) * 0.48;

    half3 rgb = refracted + half3(fresnel * 0.42 + spec + rimLine * 0.7);
    rgb.r += fresnel * 0.12;
    rgb.b += fresnel * 0.18;

    float alpha = smoothstep(0.8, -1.2, sd);
    return half4(clamp(rgb, 0.0, 1.0) * alpha, alpha);
}
"""

    /**
     * Автономный AGSL шейдер жидких стеклянных капель через smooth min (smin),
     * рисуемый напрямую в Canvas (для сплеша, перемычки меню, капель сердца, лоадера,
     * и стекающей капли на экране ошибки).
     */
    @Language("AGSL")
    const val SmoothMinMetaballStandaloneAgsl: String = """
uniform float2 size;
uniform float4 d0;
uniform float4 d1;
uniform float4 d2;
uniform float4 d3;
uniform float4 d4;
uniform float4 d5;
uniform float4 d6;
uniform float4 d7;
uniform float smoothK;
uniform float2 gyroTilt;
uniform float4 tintColor;
uniform float4 accentColor;
uniform float time;

float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / max(k, 0.001), 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

float sdDrop(float2 p, float4 drop) {
    if (drop.z <= 0.4) return 1e5;
    float stretchY = max(drop.w, 0.35);
    float2 q = p - drop.xy;
    q.y /= stretchY;
    return length(q) - drop.z;
}

float mapField(float2 p) {
    float d = sdDrop(p, d0);
    d = smin(d, sdDrop(p, d1), smoothK);
    d = smin(d, sdDrop(p, d2), smoothK);
    d = smin(d, sdDrop(p, d3), smoothK);
    d = smin(d, sdDrop(p, d4), smoothK);
    d = smin(d, sdDrop(p, d5), smoothK);
    d = smin(d, sdDrop(p, d6), smoothK);
    d = smin(d, sdDrop(p, d7), smoothK);
    return d;
}

half4 main(float2 coord) {
    float sd = mapField(coord);
    if (sd > 14.0) return half4(0.0);

    // Мягкая тень под каплями
    if (sd > 0.0) {
        float shadowAlpha = exp(-sd * 0.24) * 0.32;
        return half4(0.0, 0.0, 0.0, shadowAlpha);
    }

    float eps = 1.6;
    float gx = mapField(coord + float2(eps, 0.0)) - mapField(coord - float2(eps, 0.0));
    float gy = mapField(coord + float2(0.0, eps)) - mapField(coord - float2(0.0, eps));
    float2 g = float2(gx, gy);
    float gLen = max(length(g), 0.0001);
    float2 n2 = g / gLen;

    float thickness = clamp(-sd / max(smoothK * 1.1, 16.0), 0.0, 1.0);
    float rim = pow(1.0 - thickness, 1.85);

    float nz = sqrt(max(1.0 - rim * rim * 0.88, 0.08));
    float3 N = normalize(float3(n2 * rim, nz));
    float3 L = normalize(float3(gyroTilt.x * 0.9 + 0.3, gyroTilt.y * 0.9 - 0.55, 0.78));
    float3 V = float3(0.0, 0.0, 1.0);
    float3 H = normalize(L + V);

    float fresnel = pow(1.0 - max(dot(N, V), 0.0), 2.8);
    float specMain = pow(max(dot(N, H), 0.0), 42.0);
    float specSecondary = pow(max(dot(N, normalize(float3(-L.x, -L.y, 0.65) + V)), 0.0), 16.0) * 0.32;

    // Внутренний каустический градиент и хроматическая дисперсия на кромке
    float caustic = 0.5 + 0.5 * sin(n2.x * 4.5 + n2.y * 3.5 + time * 1.6);
    float3 glassBody = mix(tintColor.rgb, accentColor.rgb, caustic * 0.55 + rim * 0.45);
    float3 chromaticRim = float3(
        fresnel * 1.18,
        fresnel * 0.96,
        fresnel * 1.32
    );

    float crispEdge = smoothstep(2.6, 0.0, -sd);
    float3 finalRgb = glassBody * (0.18 + 0.52 * rim) + chromaticRim * 0.62 + float3(specMain * 1.05 + specSecondary + crispEdge * 0.55);

    // Прозрачный центр (без белой плёнки!) и плотная оптическая кромка
    float bodyAlpha = clamp(0.18 + rim * 0.58 + fresnel * 0.35 + specMain * 0.75 + crispEdge * 0.35, 0.0, 0.96);
    float edgeAA = smoothstep(0.6, -1.1, sd);
    float outA = bodyAlpha * edgeAA;
    return half4(clamp(finalRgb, 0.0, 1.0) * outA, outA);
}
"""

    /**
     * №21: Живой текучий фон из 4 цветов обложки + пульс от баса + блики-каустики в такт и от гироскопа.
     */
    @Language("AGSL")
    const val FluidAlbumBackgroundAgsl: String = """
uniform float2 size;
uniform float time;
uniform float bassEnergy;
uniform float beatPulse;
uniform float2 gyroTilt;
uniform float4 color0;
uniform float4 color1;
uniform float4 color2;
uniform float4 color3;

float hash(float2 p) {
    return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453);
}

float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash(i + float2(0.0, 0.0)), hash(i + float2(1.0, 0.0)), u.x),
        mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), u.x),
        u.y
    );
}

half4 main(float2 coord) {
    float2 uv = coord / max(size, float2(1.0));
    float aspect = size.x / max(size.y, 1.0);
    float2 p = float2((uv.x - 0.5) * aspect, uv.y - 0.5);

    // Параллакс и течение от гироскопа + времени
    float t = time * 0.28;
    float2 flow = p + gyroTilt * 0.085;

    // Доменное искажение (domain warping) для плавных текучих потоков
    float n1 = noise(flow * 2.3 + float2(t, -t * 0.7));
    float n2 = noise(flow * 3.1 + float2(-t * 0.8 + n1 * 1.4, t * 0.9 - n1 * 1.1));
    float2 warped = flow + float2(n1 - 0.5, n2 - 0.5) * (0.34 + bassEnergy * 0.16);

    // 4 плавающих цветовых центра из палитры обложки
    float2 cPos0 = float2(sin(t * 1.1) * 0.38, cos(t * 0.8) * 0.36);
    float2 cPos1 = float2(cos(t * 0.9 + 1.8) * 0.42, sin(t * 1.2 + 0.7) * 0.38);
    float2 cPos2 = float2(sin(t * 0.7 + 3.4) * 0.36, cos(t * 1.05 + 2.5) * 0.42);
    float2 cPos3 = float2(cos(t * 1.25 + 4.9) * 0.34, sin(t * 0.85 + 4.2) * 0.32);

    float w0 = exp(-dot(warped - cPos0, warped - cPos0) * (2.6 - bassEnergy * 0.55));
    float w1 = exp(-dot(warped - cPos1, warped - cPos1) * (2.8 - bassEnergy * 0.45));
    float w2 = exp(-dot(warped - cPos2, warped - cPos2) * 3.0);
    float w3 = exp(-dot(warped - cPos3, warped - cPos3) * 3.2);
    float wSum = max(w0 + w1 + w2 + w3, 0.001);

    float3 col = (color0.rgb * w0 + color1.rgb * w1 + color2.rgb * w2 + color3.rgb * w3) / wSum;

    // Глубокая ночная подложка, чтобы стекло и преломление максимально читались
    float3 deepBase = float3(0.025, 0.032, 0.062);
    float intensity = clamp(0.42 + wSum * 0.34 + bassEnergy * 0.22, 0.0, 1.0);
    col = mix(deepBase, col, intensity);

    // Радиальная волна от баса из центра
    float dist = length(p);
    float bassRing = exp(-pow((dist - (0.18 + beatPulse * 0.48)) * 7.5, 2.0)) * bassEnergy;

    // Тонкие каустические блики в такт музыке и наклону гироскопа
    float causticWave = sin(warped.x * 9.0 + warped.y * 7.5 - time * 1.8 + dot(gyroTilt, p) * 6.0);
    float causticLine = pow(max(causticWave, 0.0), 7.0) * (0.08 + bassEnergy * 0.24);

    // Контрастные мягкие световые пятна, через которые эффектно гнётся линза стекла
    float orb = exp(-dot(p - (cPos0 * 0.65 - gyroTilt * 0.14), p - (cPos0 * 0.65 - gyroTilt * 0.14)) * 9.5);
    col += (color0.rgb + float3(0.25)) * (bassRing * 0.34 + orb * (0.22 + bassEnergy * 0.18));
    col += mix(color1.rgb, float3(1.0), 0.5) * causticLine;

    // Деликатное виньетирование по самым краям
    float vig = 1.0 - smoothstep(0.48, 1.15, dist) * 0.36;
    return half4(clamp(col * vig, 0.0, 1.0), 1.0);
}
"""

    /**
     * №9: Жидкость внутри стеклянной капсулы громкости с живой волной на поверхности и мениском.
     */
    @Language("AGSL")
    const val LiquidVolumeCapsuleAgsl: String = """
uniform float2 size;
uniform float level;
uniform float wavePhase;
uniform float waveAmp;
uniform float tiltSlope;
uniform float4 fillColorA;
uniform float4 fillColorB;
uniform float isVertical;

half4 main(float2 coord) {
    float2 uv = coord / max(size, float2(1.0));
    float along = isVertical > 0.5 ? (1.0 - uv.y) : uv.x;
    float across = isVertical > 0.5 ? uv.x : uv.y;

    // Многогармоническая волна на поверхности жидкости + наклон от гироскопа/ускорения
    float centeredAcross = across - 0.5;
    float wave1 = sin(across * 9.42 + wavePhase) * waveAmp;
    float wave2 = sin(across * 16.5 - wavePhase * 1.45) * (waveAmp * 0.38);
    float surface = level + wave1 + wave2 + centeredAcross * tiltSlope;

    float d = along - surface;
    if (d > 0.03) {
        return half4(0.0);
    }

    float mask = smoothstep(0.015, -0.012, d);
    float depth = clamp((surface - along) / max(level, 0.05), 0.0, 1.0);

    // Градиент глубины жидкости + световые каустики
    float3 body = mix(fillColorA.rgb, fillColorB.rgb, clamp(depth * 0.85 + across * 0.2, 0.0, 1.0));
    float caustic = pow(max(sin(across * 14.0 + wavePhase * 0.8 + along * 8.0), 0.0), 5.0) * 0.24;

    // Яркая кромка поверхностного натяжения (мениск)
    float meniscus = exp(-pow(d * 65.0, 2.0)) * 0.85;
    float3 rgb = body + float3(caustic) + float3(meniscus);

    float alpha = (0.64 + depth * 0.24 + meniscus * 0.3) * mask;
    return half4(clamp(rgb, 0.0, 1.0) * alpha, clamp(alpha, 0.0, 1.0));
}
"""

    /**
     * №22: AGSL-шейдер системного Динамического Острова (IslandView):
     * слияние верхней пилюли и раскрытой карточки через полиномиальный smooth min (smin),
     * глубокая стеклянная оптика, Френель-кромка и живое свечение от музыки.
     */
    @Language("AGSL")
    const val IslandOverlayMetaballAgsl: String = """
uniform float2 size;
uniform float4 pillRect;   // cx, cy, halfW, halfH
uniform float4 cardRect;   // cx, cy, halfW, halfH
uniform float pillRadius;
uniform float cardRadius;
uniform float cardWeight;  // 0..1
uniform float smoothK;
uniform float4 glowColor;
uniform float musicActive;
uniform float time;

float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / max(k, 0.001), 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

float sdRoundBox(float2 p, float2 c, float2 halfSize, float r) {
    float rr = min(r, min(halfSize.x, halfSize.y));
    float2 q = abs(p - c) - (halfSize - float2(rr));
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - rr;
}

half4 main(float2 coord) {
    float dPill = sdRoundBox(coord, pillRect.xy, pillRect.zw, pillRadius);
    float d = dPill;
    if (cardWeight > 0.01) {
        float dCard = sdRoundBox(coord, cardRect.xy, cardRect.zw, cardRadius);
        d = smin(dPill, dCard, smoothK * cardWeight);
    }

    // Внешнее музыкальное свечение + тень
    if (d > 0.0) {
        float shadow = exp(-d * 0.09) * 0.42;
        float glow = exp(-d * 0.065) * musicActive * (0.48 + 0.12 * sin(time * 4.5));
        float3 outRgb = glowColor.rgb * glow;
        float outA = clamp(shadow + glow, 0.0, 0.92);
        return half4(outRgb, outA);
    }

    // Внутри тёмного жидкого стекла острова: чистый глубокий центр + Френель-кромка
    float edge = clamp(1.0 - (-d) / 14.0, 0.0, 1.0);
    float fresnel = pow(edge, 2.8);
    float sweep = 0.5 + 0.5 * sin(coord.x * 0.02 - coord.y * 0.015 + time * 1.4);

    float3 obsidian = float3(0.035, 0.042, 0.068);
    float3 rimColor = mix(float3(0.75, 0.86, 1.0), glowColor.rgb, 0.45 * musicActive + 0.25);
    float crispRim = smoothstep(2.4, 0.0, -d);

    float3 rgb = obsidian + rimColor * (fresnel * (0.28 + 0.24 * sweep) + crispRim * 0.52);
    float alpha = smoothstep(0.8, -1.0, d) * 0.94;
    return half4(clamp(rgb, 0.0, 1.0) * alpha, alpha);
}
"""
}
