"""Original dimensional training catalogue. Numeric product facts, no copied assets.
All dimensions are mm. Nominal/approximate outside diameters are not field measurements.
"""
LV_SOURCE="https://www.meusel-kabeltechnik.de/starkstromkabel-06-1-kv/nayy-j-06-1-kv"
MV_SOURCE="https://products.lappgroup.com/online-catalogue/power-and-control-cables/building-installation/medium-voltage-cables/na2xs2y.html"
KSR_SOURCE="https://zis-kunststoff.de/produkte/kabelschutzrohre"
PE_SOURCE="https://www.kunststoffrohrsysteme.de/technische-informationen-pe-rohrsysteme/index.php?zurueck=1"
EF_SOURCE="https://www.ntgplastik.com/de/produkte/elektroschweissfittings/elektroschweissmuffe/"
TEE_SOURCE="https://www.plasson.de/produkt-kategorie/schweissfittings/formteile-stutzenfittings-schweissfittings/t-stueck-90-egal-lang-pe-100-sdr-11/"
ELBOW_SOURCE="https://www.plasson.de/produkt-kategorie/schweissfittings/formteile-stutzenfittings-schweissfittings/bogen-90-gedrueckt-pe-100-sdr-11/"
REDUCER_SOURCE="https://www.plasson.de/produkt-kategorie/schweissfittings/formteile-stutzenfittings-schweissfittings/reduktion-zentrisch-lang-pe-100-sdr-11/"
LV_JOINT_SOURCE="https://www.cellpack.com/wp-content/uploads/cafpi_import_media/TD_M-GG_353742_CELLPACK_DE.PDF"
MV_JOINT_SOURCE="https://www.cellpack.com/wp-content/uploads/cafpi_import_media/TD_CHM_194074_CELLPACK_EN.PDF"

CATALOG=[]
def cable(family,kv,cores,section,od,source):
    CATALOG.append(dict(id=f"{family}_{kv}kV_{cores}x{section}",class_id=12,
        family=family,voltage_kv=kv,cores=cores,section_mm2=section,outer_mm=od,
        source=source,diameter_kind="manufacturer_approximate"))
for section,od in ((25,27),(35,30),(50,31),(70,35),(95,39),(120,42),(150,47),(185,53)):
    cable("NAYY-J",1,4,section,od,LV_SOURCE)
for kv,rows in ((10,((50,25),(70,26),(95,28),(120,30),(150,31),(185,33),(240,35),(300,37),(400,41),(500,43),(630,47))),
                (20,((50,29),(70,31),(95,32),(120,34),(150,35),(185,37),(240,39),(300,41),(400,44),(500,47),(630,50))),
                (30,((50,34),(70,36),(95,37),(120,39),(150,40),(185,42),(240,44),(300,46),(400,49),(500,52),(630,56)))):
    for section,od in rows:cable("NA2XS2Y",kv,1,section,od,MV_SOURCE)
for od,wall in ((110,3.4),(125,3.9),(160,4.9)):
    CATALOG.append(dict(id=f"KSR_PEHD_{od}x{wall}",class_id=13,family="Kabelschutzrohr PE-HD glatt",
        outer_mm=od,wall_mm=wall,source=KSR_SOURCE,diameter_kind="nominal_outer"))
for cls,medium in ((14,"water"),(15,"gas")):
    for od,wall in ((63,5.8),(90,8.2),(110,10),(125,11.4),(140,12.7),(160,14.6),(180,16.4),(200,18.2),(225,20.5)):
        CATALOG.append(dict(id=f"PE100_SDR11_{medium}_{od}",class_id=cls,family="PE100 SDR11",
            medium=medium,outer_mm=od,wall_mm=wall,source=PE_SOURCE,diameter_kind="nominal_outer"))
# d -> external body diameter, overall length; compatible SDR11 series.
EF={63:(82,106),90:(115,124),110:(137,144),125:(155,154),140:(171,162),
    160:(196,172),180:(219,184),200:(241,198),225:(272,212)}
# d -> overall run length, center-to-branch end, long equal tee.
TEE={63:(216,105),90:(277,137),110:(321,162),125:(350,176),140:(399,200),160:(413,206),
     180:(528,260),200:(505,253),225:(559,278)}
# d -> straight weld end, center-to-end (90 degree pressed elbow, r=1.5d).
ELBOW={63:(100,220),90:(100,260),110:(150,340),125:(150,363),140:(150,385),
       160:(150,415),180:(150,445),200:(150,475),225:(150,513)}
# (large,small) -> total length, large and small weld ends.
REDUCER={(90,63):(182,79,70),(110,90):(186,84,81),(125,90):(202,91,80),
         (140,110):(230,112,89),(160,110):(254,110,89)}
# Manufacturer nominal fitting dimensions; z is catalogue centre-to-end.
BEND_SOURCES={
    30:"https://www.plasson.de/produkt-kategorie/schweissfittings/formteile-stutzenfittings-schweissfittings/bogen-30-gedrueckt-pe-100-sdr-11/",
    45:"https://www.plasson.de/produkt-kategorie/schweissfittings/formteile-stutzenfittings-schweissfittings/bogen-45-gedrueckt-pe-100-sdr-11/",
    90:ELBOW_SOURCE}
BENDS={
    30:{63:(100,150),90:(100,160),110:(150,219),125:(150,225),140:(150,231),
        160:(150,239),180:(150,247),200:(150,255),225:(150,266)},
    45:{63:(100,161),90:(100,177),110:(150,243),125:(150,253),140:(150,262),
        160:(150,274),180:(150,287),200:(150,299),225:(150,315)},
    90:ELBOW}
CAP_SOURCE="https://www.plasson.de/produkt-kategorie/schweissfittings/formteile-stutzenfittings-schweissfittings/endkappe-lang-pe-100-sdr-11/"
ENDCAP={63:84,90:109,110:122,125:128,140:136,160:156,180:167,200:180,225:203}
LV_JOINT=dict(id="Cellpack_M5GG_353742",outer_mm=110,height_mm=120,length_mm=550,source=LV_JOINT_SOURCE)
# The CHM sheet states length but not finished outer diameter; never substitute
# the internal connector diameter as outer diameter. Pending verified OD.
MV_JOINT_PENDING=dict(id="Cellpack_CHM_194074",voltage_kv=10,length_mm=650,outer_mm=None,source=MV_JOINT_SOURCE)

# TE Raychem catalogue p.107: D and L refer to the joint body, not the
# cable sheath or bare connector. Nominal envelope; not installation approval.
SXSU_SOURCE="https://www.hesselmann.de/data-download/produktinfo/mittelspannung.pdf#page=32"
MV_JOINTS=[]
for kv,rows in (
    (10,(("3111",35,70,550,55),("3121",95,185,600,65),("3131",185,300,650,70),
         ("3141",300,500,700,75),("4141",400,630,750,80))),
    (20,(("5121",25,95,600,58),("5131",95,240,650,68),("5141",240,500,750,78),
         ("5151",630,800,750,95))),
    (30,(("6122",35,150,750,76),("6132",150,300,750,82),
         ("6142",400,630,850,95),("6151",500,800,950,105)))):
    for model,lo,hi,length,od in rows:
        MV_JOINTS.append(dict(id="Raychem_SXSU-"+model,kind="MV_Schrumpfmuffe",
            voltage_kv=kv,min_section_mm2=lo,max_section_mm2=hi,
            outer_mm=od,length_mm=length,source=SXSU_SOURCE,
            shape_kind="nominal_envelope_approximation"))

def compatible_mv_joints(cable):
    if cable.get("class_id")!=12 or cable.get("cores")!=1:return []
    return [j for j in MV_JOINTS if j["voltage_kv"]==cable["voltage_kv"]
            and j["min_section_mm2"]<=cable["section_mm2"]<=j["max_section_mm2"]
            and j["outer_mm"]>cable["outer_mm"]]

def compatible_options(lane_width):
    return [p for p in CATALOG if p["outer_mm"]*.001<=lane_width*.64]

def self_test():
    assert len({p["id"] for p in CATALOG})==len(CATALOG)
    assert {p["voltage_kv"] for p in CATALOG if p["class_id"]==12}=={1,10,20,30}
    for p in CATALOG:
        assert 0<p["outer_mm"]<=225 and p["source"].startswith("https://")
        if "wall_mm" in p:assert 0<2*p["wall_mm"]<p["outer_mm"]
    for d,(od,length) in EF.items():assert od>d and length>0
    assert MV_JOINT_PENDING["outer_mm"] is None
    assert {j["voltage_kv"] for j in MV_JOINTS}=={10,20,30}
    assert len({j["id"] for j in MV_JOINTS})==len(MV_JOINTS)
    assert all(j["length_mm"]>0 and j["outer_mm"]>0 for j in MV_JOINTS)
    assert set(BENDS)=={30,45,90}
    for angle,rows in BENDS.items():
        assert set(rows)==set(ENDCAP)
        for d,(le,z) in rows.items():assert z>=le>0 and d>0
    assert all(length>0 for length in ENDCAP.values())
