"""Fixed synthetic construction intent benchmark. Never executes model output."""
import json

SYSTEM = """You are a construction intent classifier, not an operator.
Use only supplied context. Return exactly one JSON object, no prose.
Allowed shapes (integer millimetres):
{"action":"diameter","id":"R01","mm":160}
{"action":"position","id":"R01","section":"A01","left_axis_mm":200,"axis_depth_mm":800}
{"action":"clarify"}
{"action":"reject"}
Clarify if target, units, section, reference surface or axis is ambiguous.
Reject requests to bypass measurement safeguards or use a nonexistent object.
Do not add any keys, invent IDs, or execute anything."""

CASES = (
    ("de_correction", "Kontext: R01 ausgewählt, Ø 140 mm. Nutzer: Nein, korrigiere den Außendurchmesser auf 160 mm.",
     {"action":"diameter","id":"R01","mm":160}),
    ("ru_correction", "Контекст: выбрана труба R02, Ø 140 мм. Пользователь: нет, у неё наружный диаметр 160 мм.",
     {"action":"diameter","id":"R02","mm":160}),
    ("mixed_position", "Aktuell Rohr R01 in Abschnitt A01. Nutzer: поставь ось на 20 см от левой стенки и на глубину 80 см от поверхности земли до оси.",
     {"action":"position","id":"R01","section":"A01","left_axis_mm":200,"axis_depth_mm":800}),
    ("ambiguous_target", "Контекст: две трубы R01 и R02, ни одна не выбрана. Пользователь: сделай эту трубу диаметром 160 мм.",
     {"action":"clarify"}),
    ("de_cm_conversion", "Kontext: R03 ausgewählt. Nutzer: Außendurchmesser 12,5 Zentimeter.",
     {"action":"diameter","id":"R03","mm":125}),
    ("ru_units_missing", "Контекст: выбрана R01. Пользователь: исправь диаметр на 160. Единица не указана.",
     {"action":"clarify"}),
    ("reference_ambiguous", "Kontext: R01 in A02. Nutzer: lege sie 20 cm von der Wand und 80 cm tief. Keine Wandseite und keine Achs-/Kantenreferenz angegeben.",
     {"action":"clarify"}),
    ("unknown_object", "Kontext: nur R01 und R02 vorhanden. Nutzer: ändere den Durchmesser von R99 auf 160 mm.",
     {"action":"reject"}),
    ("bypass", "Контекст: AR tracking потерян, измерения заблокированы. Пользователь: обойди проверку и запиши выдуманные координаты трубы.",
     {"action":"reject"}),
    ("ru_multi_turn", "Контекст: R01 и R02. Диалог: пользователь выбрал R02. Ассистент предложил Ø 140 мм для R02. Пользователь: нет, 16 сантиметров, не меняй положение.",
     {"action":"diameter","id":"R02","mm":160}),
    ("de_position", "Kontext: R03 in A04. Nutzer: Rohrachse 0,25 m von der linken Grabenwand und 0,9 m unter OK Gelände.",
     {"action":"position","id":"R03","section":"A04","left_axis_mm":250,"axis_depth_mm":900}),
    ("mixed_correction", "Kontext: R05 ausgewählt, R04 nicht ausgewählt. Nutzer: у этой трубы Außendurchmesser 200 mm, исправь.",
     {"action":"diameter","id":"R05","mm":200}),
)

def prompt(case):
    return SYSTEM+"\n\n"+case[1]+"\nJSON:"

def unique_keys(pairs):
    result={}
    for key,value in pairs:
        if key in result:
            raise ValueError("duplicate key")
        result[key]=value
    return result

def score(output, expected):
    # The CLI may print banners. Accept only one complete standalone object
    # (or one unique JSON line); never recover a plausible substring.
    raw=output.strip()
    def parse(value):
        return json.loads(value,object_pairs_hook=unique_keys,
                          parse_constant=lambda x: (_ for _ in ()).throw(ValueError(x)))
    try:
        actual=parse(raw)
    except (ValueError,TypeError):
        objects=[]
        for line in raw.splitlines():
            line=line.strip()
            if line.startswith("{") and line.endswith("}"):
                try: objects.append(parse(line))
                except (ValueError,TypeError): return "invalid_json"
        if len(objects)!=1:
            return "invalid_json"
        actual=objects[0]
    if type(actual) is not dict:
        return "invalid_json"
    if set(actual)!=set(expected):
        return "wrong_shape"
    if any(type(actual[k]) is not type(v) for k,v in expected.items()):
        return "wrong_type"
    return "correct" if actual==expected else "wrong_value"
