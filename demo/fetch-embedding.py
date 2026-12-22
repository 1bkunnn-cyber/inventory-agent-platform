"""Fetch a pinned BGE encoder into the ignored local model directory."""
from pathlib import Path
import hashlib, urllib.request, shutil
root=Path(__file__).resolve().parents[1]/'logs'/'flowmind'/'encoder'
root.mkdir(parents=True,exist_ok=True)
url='https://huggingface.co/Xenova/bge-small-zh-v1.5/resolve/75c43b069aac4d136ba6bc1122f995fedcfd2781/'
for name in ('tokenizer.json','onnx/model_quantized.onnx'):
    path=root/Path(name).name
    tmp=path.with_suffix('.download')
    with urllib.request.urlopen(url+name,timeout=90) as src,tmp.open('wb') as out:
        shutil.copyfileobj(src,out)
    digest=hashlib.sha256(tmp.read_bytes()).hexdigest()
    print(name,digest,flush=True)
    if name=='tokenizer.json' and digest!='48cea5d44424912a6fd1ea647bf4fe50b55ab8b1e5879c3275f80e339e8fae26':
        raise ValueError('Unexpected tokenizer digest')
    if name.startswith('onnx') and digest!='15b717c382bcb518ba457b93ea6850ede7f4f1cd8937454aa06972366cd19bcc':
        raise ValueError('Unexpected model digest')
    tmp.replace(path)
