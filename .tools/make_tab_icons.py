from PIL import Image, ImageDraw
import os

OUT = r"D:\Projecets\VolunteerAPP\miniprogram\assets\tabbar"
S = 81
NORMAL = (96, 113, 105, 255)     # #607169
ACTIVE = (23, 99, 78, 255)       # #17634e

def canvas():
    return Image.new("RGBA", (S, S), (0, 0, 0, 0))

def house(d, c):
    d.polygon([(40, 14), (66, 34), (60, 34), (60, 62), (46, 62), (46, 48), (35, 48), (35, 62), (21, 62), (21, 34), (15, 34)], fill=c)
    d.rounded_rectangle([15, 34, 66, 40], radius=2, fill=c)

def calendar(d, c):
    d.rounded_rectangle([14, 20, 67, 66], radius=8, outline=c, width=6)
    d.line([(14, 36), (67, 36)], fill=c, width=6)
    d.rounded_rectangle([26, 10, 33, 26], radius=3, fill=c)
    d.rounded_rectangle([48, 10, 55, 26], radius=3, fill=c)
    d.rounded_rectangle([26, 44, 36, 55], radius=2, fill=c)

def gift(d, c):
    d.rounded_rectangle([14, 34, 67, 68], radius=6, fill=c)
    d.rounded_rectangle([10, 22, 71, 38], radius=5, fill=c)
    d.rectangle([35, 34, 46, 68], fill=(255, 255, 255, 0))
    d.line([(40, 22), (40, 68)], fill=(255, 255, 255, 0), width=0)
    d.rounded_rectangle([36, 22, 45, 68], radius=2, fill=(255, 255, 255, 235))
    # bow
    d.ellipse([22, 12, 40, 26], outline=c, width=5)
    d.ellipse([41, 12, 59, 26], outline=c, width=5)

def person(d, c):
    d.ellipse([28, 12, 53, 37], fill=c)
    d.pieslice([14, 40, 67, 96], 180, 360, fill=c)

icons = {"home": house, "activities": calendar, "rewards": gift, "profile": person}
for name, fn in icons.items():
    for suffix, color in (("", NORMAL), ("-active", ACTIVE)):
        img = canvas()
        fn(ImageDraw.Draw(img), color)
        img.save(os.path.join(OUT, name + suffix + ".png"))
        print(name + suffix, os.path.join(OUT, name + suffix + ".png"))
