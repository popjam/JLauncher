import sys,os
from PIL import Image,ImageDraw
out=sys.argv[1];h=int(sys.argv[2]);fs=sys.argv[3:]
ims=[]
for f in fs:
    im=Image.open(f).convert('RGB');im=im.resize((int(im.width*h/im.height),h));d=ImageDraw.Draw(im);d.rectangle([0,0,im.width,14],fill='#803');d.text((2,1),os.path.basename(f)[:40],fill='white');ims.append(im)
cols=max(1,1900//(max(i.width for i in ims)+6));w=max(i.width for i in ims)+6
s=Image.new('RGB',(w*min(cols,len(ims)),(h+6)*((len(ims)+cols-1)//cols)),'#555')
for i,im in enumerate(ims): s.paste(im,((i%cols)*w,(i//cols)*(h+6)))
s.save(out)
