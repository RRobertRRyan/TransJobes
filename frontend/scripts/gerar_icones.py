"""Uso: python scripts/gerar_icones.py <logo.jpeg> public src/assets  (requer Pillow)

Gera os ícones do frontend a partir da identidade visual da logo circular Trans Jobes.

- Ícones pequenos (aba: 16/32/48 e favicon.ico): emblema simplificado SEM texto — círculo preto,
  faixa verde, "estrada" (tracejado branco) em cima e "trilho" (linha com dormentes) embaixo.
- Ícones grandes (apple-touch 180, PWA 192/512): a logo circular original recortada no círculo,
  sem o fundo de foto ao redor, onde o texto "Trans Jobes" ainda é legível.
"""
import os, sys
from PIL import Image, ImageDraw

LOGO, PUBLIC, ASSETS = sys.argv[1], sys.argv[2], sys.argv[3]
VERDE, PRETO, BRANCO = (0, 165, 79, 255), (10, 10, 10, 255), (255, 255, 255, 255)


def emblema(px: int, detalhado: bool) -> Image.Image:
    minimo = px <= 16  # 16 px: aro de 1 px inteiro, sem tracejado (vira borrão)
    """Desenha em 64 unidades, 16x supersample, e reduz com LANCZOS."""
    k = 16 * px / 64
    S = int(64 * k)
    im = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    u = lambda v: round(v * k)
    anel = 4 if minimo else 2.2
    # disco preto com aro verde fino (o aro mantém o ícone visível em abas escuras)
    d.ellipse([0, 0, S - 1, S - 1], fill=VERDE)
    d.ellipse([u(anel), u(anel), S - 1 - u(anel), S - 1 - u(anel)], fill=PRETO)
    # faixa verde horizontal recortada no círculo
    faixa = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    fd = ImageDraw.Draw(faixa)
    fd.rectangle([0, u(19), S, u(45)], fill=VERDE)
    # estrada: tira preta com tracejado branco
    fd.rectangle([0, u(22), S, u(28.5)], fill=PRETO)
    tr = 7 if detalhado else 9
    x = 4 if not minimo else 99
    while x < 64:
        fd.rectangle([u(x), u(24.6), u(x + tr * 0.62), u(26.4)], fill=BRANCO)
        x += tr
    # barra branca (o "texto" da marca, abstraído)
    fd.rectangle([0, u(31), S, u(35.5) if detalhado else u(36.5)], fill=BRANCO)
    # trilho: linha preta com dormentes brancos
    if detalhado:
        x = 3
        while x < 64:
            fd.rectangle([u(x), u(38), u(x + 1.6), u(43)], fill=BRANCO)
            x += 3.4
        fd.rectangle([0, u(39.6), S, u(41.2)], fill=PRETO)
    else:
        fd.rectangle([0, u(39), S, u(42)], fill=PRETO)
    mascara = Image.new('L', (S, S), 0)
    ImageDraw.Draw(mascara).ellipse([u(anel), u(anel), S - 1 - u(anel), S - 1 - u(anel)], fill=255)
    im.paste(faixa, (0, 0), Image.composite(faixa.split()[3], Image.new('L', (S, S), 0), mascara))
    return im.resize((px, px), Image.LANCZOS)


def logo_circular(px: int, fundo=None) -> Image.Image:
    """Recorta a logo no círculo (centro 348,363 · raio ~355 medidos na imagem) e remove a foto de fundo."""
    src = Image.open(LOGO).convert('RGB')
    cx, cy, r = 348, 363, 351
    lado = 2 * r
    quad = Image.new('RGB', (lado, lado), (0, 0, 0))
    quad.paste(src, (r - cx, r - cy))  # áreas fora da imagem ficam pretas (o disco é preto)
    big = 4 * px
    quad = quad.resize((big, big), Image.LANCZOS)
    mascara = Image.new('L', (big, big), 0)
    ImageDraw.Draw(mascara).ellipse([0, 0, big - 1, big - 1], fill=255)
    out = Image.new('RGBA', (big, big), fundo or (0, 0, 0, 0))
    out.paste(quad, (0, 0), mascara)
    return out.resize((px, px), Image.LANCZOS)


os.makedirs(PUBLIC, exist_ok=True)
pequeno = {16: emblema(16, False), 32: emblema(32, False), 48: emblema(48, True)}
pequeno[16].save(os.path.join(PUBLIC, 'favicon-16x16.png'))
pequeno[32].save(os.path.join(PUBLIC, 'favicon-32x32.png'))
pequeno[48].save(os.path.join(PUBLIC, 'favicon.ico'), sizes=[(16, 16), (32, 32), (48, 48)],
                 append_images=[pequeno[16], pequeno[32]])
# iOS não aceita transparência: fundo preto (o disco também é preto, então o círculo some na borda)
logo_circular(180, (0, 0, 0, 255)).convert('RGB').save(os.path.join(PUBLIC, 'apple-touch-icon.png'))
logo_circular(192).save(os.path.join(PUBLIC, 'icon-192.png'))
logo_circular(512).save(os.path.join(PUBLIC, 'icon-512.png'))
emblema(256, True).save(os.path.join(ASSETS, 'emblema.png'))
# prévia ampliada para conferência
prev = Image.new('RGBA', (16 * 8 + 32 * 4 + 48 * 3 + 40, 160), (32, 33, 36, 255))
x = 10
for px, z in ((16, 8), (32, 4), (48, 3)):
    prev.paste(pequeno[px].resize((px * z, px * z), Image.NEAREST), (x, 10), pequeno[px].resize((px * z, px * z), Image.NEAREST))
    x += px * z + 10
prev.save(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'previa-favicon.png'))
print('ok')
