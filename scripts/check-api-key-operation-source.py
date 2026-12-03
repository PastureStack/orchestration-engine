"""Fast read-only c03-source-inputs-v1 check; native Java projection stays required.

This verifies source binding and tuple integrity, not permission semantics or
runtime authorization. Updating the reviewed contract is deliberately separate.
"""
import hashlib,json,re
from pathlib import Path

def sha(data):return hashlib.sha256(data).hexdigest()
def verify(root,contract):
    inputs=contract['sourceInputs']
    if inputs.get('algorithm')!='c03-source-inputs-v1':raise ValueError('SourceInputAlgorithmChanged')
    anchors=set(inputs['anchors']);markers=inputs['markers'];sources={}
    for folder in ('code','resources'):
        for path in (root/folder).rglob('*'):
            if not path.is_file():continue
            name=path.relative_to(root).as_posix()
            if '/target/' in name:continue
            frozen=name.startswith('resources/content/schema/v1/') and name.endswith('.ser')
            schema='/schema/' in name and name.endswith('.json')
            java='/src/main/java/' in name and name.endswith('.java')
            xml='/src/main/resources/META-INF/cattle/' in name and name.endswith('.xml')
            if not (frozen or schema or java or xml):continue
            raw=path.read_bytes();text='' if frozen else raw.decode('utf-8',errors='replace')
            if frozen or schema or xml and '<process:' in text or java and (path.name in anchors or name.endswith('Constants.java') or re.search(r'\bimplements[^\{]*\b(?:ActionHandler|LinkHandler)\b',text) or any(m in text for m in markers)):
                sources[name]=sha(raw if frozen else text.replace('\r\n','\n').encode())
    fingerprint=sha(''.join(name+' '+value+'\n' for name,value in sorted(sources.items())).encode())
    if len(sources)!=inputs['count'] or fingerprint!=inputs['sha256']:
        raise ValueError('SourceInputsChanged: re-extract and review, never auto-approve')
    tuples=contract['tuples']
    if (any(len(row)!=6 or not all(isinstance(v,str) for v in row) for row in tuples)
            or len({tuple(row[:5]) for row in tuples})!=len(tuples)
            or len(tuples)!=contract['tupleCount']
            or sha(''.join('|'.join(row)+'\n' for row in tuples).encode())!=contract['tupleSha256']):
        raise ValueError('OperationTuplesChanged')
    return {'status':'API_OPERATION_SOURCE_INPUTS_OK','count':len(sources),'sha256':fingerprint,
            'tupleCount':len(tuples),'scope':'source binding and tuple integrity, not native authorization'}
if __name__=='__main__':
    root=Path(__file__).resolve().parents[1]
    print(json.dumps(verify(root,json.loads((root/'scripts/api-key-operation-contract.json').read_text()))))
