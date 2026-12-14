"""Research-only role inference on explicitly observed network connectivity.
Physical classes and neural weights remain untouched. No automatic survey edits.
"""
from collections import defaultdict, deque

TRUSTED = {"survey_plan", "user_verified", "documented_connection"}
ROLES = {"hausanschluss", "haupttrasse"}


def infer_role(target, edges, nodes, attestations=()):
    """Edges carry id, a, b, utility and connection_verified; nodes map id to kind.
    Caller must independently establish node, edge and attestation provenance.
    Only explicit trusted attestation on this edge confirms a role. Topology suggests it.
    Unknown or contradictory evidence never becomes a negative training label.
    """
    index = {}
    for e in edges:
        k = e["id"]
        if k in index or e["a"] == e["b"] or e["a"] not in nodes or e["b"] not in nodes:
            raise ValueError("Invalid edge identity or endpoints")
        index[k] = e
    if target not in index:
        raise ValueError("Unknown target")
    edge = index[target]
    claims = {a["role"] for a in attestations
              if a.get("edge_id") == target and a.get("role") in ROLES
              and a.get("source") in TRUSTED and str(a.get("reference") or "").strip()}

    def result(status, reason):
        return {"status": status, "reason": reason, "automatic_edit": False,
                "training_label": None}

    if len(claims) > 1:
        return result("unknown", "conflicting_attestations")
    if claims:
        return result("confirmed_" + next(iter(claims)), "explicit_attestation")
    if edge.get("connection_verified") is not True or not edge.get("utility"):
        return result("unknown", "unverified_target")
    graph = defaultdict(list)
    for k, e in index.items():
        if k != target and e.get("connection_verified") is True and e.get("utility") == edge["utility"]:
            graph[e["a"]].append(e["b"])
            graph[e["b"]].append(e["a"])

    def reachable(start):
        seen = {start}
        q = deque([start])
        while q:
            for nxt in graph[q.popleft()]:
                if nxt not in seen:
                    seen.add(nxt)
                    q.append(nxt)
        return seen

    left, right = reachable(edge["a"]), reachable(edge["b"])
    if left & right:
        return result("unknown", "alternative_path")
    l, r = ({nodes[n] for n in group} for group in (left, right))
    for main, house in ((l, r), (r, l)):
        if ("verified_main" in main and "verified_building_entry" not in main
                and "verified_building_entry" in house and "verified_main" not in house):
            return result("candidate_hausanschluss", "verified_topological_context")
    return result("unknown", "insufficient_topological_context")


def selftest():
    import unittest
    class RoleTests(unittest.TestCase):
        def setUp(self):
            self.nodes = {"m":"verified_main", "j":"junction", "b":"verified_building_entry", "x":"unknown", "m2":"verified_main"}
            self.edges = [self.edge("main", "m", "j"), self.edge("target", "j", "b")]
        def edge(self, id, a, b, utility="water", verified=True):
            return dict(id=id,a=a,b=b,utility=utility,connection_verified=verified)
        def claim(self, role="hausanschluss", source="survey_plan", reference="plan-1", edge_id="target"):
            return dict(edge_id=edge_id,role=role,source=source,reference=reference)
        def run_role(self, claims=()):
            r=infer_role("target",self.edges,self.nodes,claims)
            self.assertFalse(r["automatic_edit"])
            self.assertIsNone(r["training_label"])
            return r["status"]
        def test_candidate(self): self.assertEqual(self.run_role(),"candidate_hausanschluss")
        def test_reverse(self):
            self.edges[1]["a"],self.edges[1]["b"]="b","j"
            self.assertEqual(self.run_role(),"candidate_hausanschluss")
        def test_unknown_building(self):
            self.nodes["b"]="unknown"
            self.assertEqual(self.run_role(),"unknown")
        def test_unverified_target(self):
            self.edges[1]["connection_verified"]=False
            self.assertEqual(self.run_role(),"unknown")
        def test_unverified_link(self):
            self.edges[0]["connection_verified"]=False
            self.assertEqual(self.run_role(),"unknown")
        def test_cross_utility(self):
            self.edges[0]["utility"]="electricity"
            self.assertEqual(self.run_role(),"unknown")
        def test_loop(self):
            self.edges += [self.edge("extra1","j","x"),self.edge("extra2","x","b")]
            self.assertEqual(self.run_role(),"unknown")
        def test_two_mains(self):
            self.edges.append(self.edge("extra","b","m2"))
            self.assertEqual(self.run_role(),"unknown")
        def test_confirmed_house(self): self.assertEqual(self.run_role([self.claim()]),"confirmed_hausanschluss")
        def test_confirmed_main(self): self.assertEqual(self.run_role([self.claim("haupttrasse")]),"confirmed_haupttrasse")
        def test_conflict(self): self.assertEqual(self.run_role([self.claim(),self.claim("haupttrasse")]),"unknown")
        def test_untrusted(self): self.assertEqual(self.run_role([self.claim(source="model_prediction")]),"candidate_hausanschluss")
        def test_missing_reference(self): self.assertEqual(self.run_role([self.claim(reference="")]),"candidate_hausanschluss")
        def test_duplicate(self):
            self.edges.append(self.edges[1].copy())
            with self.assertRaises(ValueError): self.run_role()
    suite=unittest.defaultTestLoader.loadTestsFromTestCase(RoleTests)
    return unittest.TextTestRunner(verbosity=2).run(suite).wasSuccessful()

if __name__ == "__main__":
    raise SystemExit(0 if selftest() else 1)
