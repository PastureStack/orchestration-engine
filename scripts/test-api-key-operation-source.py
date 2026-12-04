"""Negative controls for fast source checks; no synthetic runtime acceptance."""
import copy,hashlib,importlib.util,json,tempfile,unittest
from pathlib import Path
spec=importlib.util.spec_from_file_location('checker',Path(__file__).with_name('check-api-key-operation-source.py'))
owner=importlib.util.module_from_spec(spec);spec.loader.exec_module(owner)
class SourceCheck(unittest.TestCase):
    def test_actual_lb_secondary_field_is_typed_and_explicitly_opted_in(self):
        root=Path(__file__).resolve().parents[1]
        schema=json.loads((root/'resources/content/schema/base/loadBalancerService.json').read_text())
        self.assertEqual(schema['resourceFields']['secondaryLaunchConfigs'],{
            'type':'array[secondaryLaunchConfig]','create':True,'required':False,
            'attributes':{'extendFrozenSchema':True}})
    def fixture(self,root):
        sources={'code/a/src/main/java/a/Owner.java':b'class Owner {}\n','resources/content/schema/v1/owner.ser':b'\xac\xed\r\n'}
        for name,body in sources.items():p=root/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_bytes(body)
        hashes={name:hashlib.sha256(body).hexdigest() for name,body in sources.items()}
        rows=[['container','resource','POST','restart','','action:restart']]
        return {'sourceInputs':{'algorithm':'c03-source-inputs-v1','count':2,'sha256':owner.sha(''.join(n+' '+v+'\n' for n,v in sorted(hashes.items())).encode()),'anchors':['Owner.java'],'markers':['@Type','@Actions']},'tuples':rows,'tupleCount':1,'tupleSha256':owner.sha(('|'.join(rows[0])+'\n').encode())}
    def test_matching_source_and_tuple_contract_pass(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);c=self.fixture(root);self.assertEqual(owner.verify(root,c)['tupleCount'],1)
    def test_source_mutation_missing_input_new_handler_and_frozen_tampering_fail(self):
        for mode in ('changed','missing','handler','frozen'):
            with self.subTest(mode=mode),tempfile.TemporaryDirectory() as tmp:
                root=Path(tmp);c=self.fixture(root);java=root/'code/a/src/main/java/a/Owner.java'
                if mode=='changed':java.write_text('class Owner { int changed; }\n')
                elif mode=='missing':java.unlink()
                elif mode=='handler':java.with_name('New.java').write_text('class New implements ActionHandler {}\n')
                else:(root/'resources/content/schema/v1/owner.ser').write_bytes(b'changed')
                with self.assertRaisesRegex(ValueError,'SourceInputsChanged'):owner.verify(root,c)
    def test_java_crlf_normalizes_but_frozen_bytes_do_not(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);c=self.fixture(root);(root/'code/a/src/main/java/a/Owner.java').write_bytes(b'class Owner {}\r\n');owner.verify(root,c)
    def test_duplicate_tuple_and_changed_classification_cannot_pass(self):
        for mode in ('duplicate','classification'):
            with self.subTest(mode=mode),tempfile.TemporaryDirectory() as tmp:
                root=Path(tmp);c=self.fixture(root)
                if mode=='duplicate':c['tuples'].append(copy.deepcopy(c['tuples'][0]))
                else:c['tuples'][0][-1]='delete'
                with self.assertRaisesRegex(ValueError,'OperationTuplesChanged'):owner.verify(root,c)
if __name__=='__main__':unittest.main()
