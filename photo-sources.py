import urllib.request as u,concurrent.futures as f,io
from PIL import Image
ids="1613490493576-7fde63acd811 1470770841072-f978cf4d019e 1600210492486-724fe5c67fb0 1564013799919-ab600027ffc6 1510798831971-661eb04b3739 1566073771259-6a8506099945 1611892440504-42a792e24d32 1618773928121-c32242e63f39 1505693416388-ac5ce068fe85 1500530855697-b586d89ba3ee 1501785888041-af3ef285b470 1500648767791-00dcc994a43e".split()
def save(pair):
 i,k=pair
 for w in (900,800,1200):
  try:
   url='https://images.unsplash.com/photo-'+k+'?w='+str(w)
   im=Image.open(io.BytesIO(u.urlopen(url,timeout=10).read())).convert('RGB')
   im.thumbnail((900,650) if i!=11 else (128,160))
   im.save('homestay-miniprogram/assets/%s.jpg'%i,quality=81)
   print(i,url)
   return
  except Exception as e:print(e)
with f.ThreadPoolExecutor(12) as p:list(p.map(save,enumerate(ids)))
