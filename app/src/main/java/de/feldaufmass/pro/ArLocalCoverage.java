package de.feldaufmass.pro;

/** Local sampling priority, not an absolute position accuracy assessment. */
final class ArLocalCoverage {
    enum Deficit {
        NONE(""), LANDMARKS("Feste, strukturierte Umgebung erfassen"),
        SPREAD("Mehr Umgebung erfassen – Merkmale breiter verteilen"),
        POSITIONS("Langsam seitlich bewegen – weitere Kamerapositionen"),
        DIRECTIONS("Weitere Blickwinkel aufnehmen"),
        PROVENANCE("Verlässliche Orientierungspunkte erneut erfassen");
        final String hint;Deficit(String hint){this.hint=hint;}
    }
    final int points,cells,positions,directions,reliable,reliableCells;
    final String quality;
    final Deficit deficit;
    ArLocalCoverage(int points,int cells,int positions,int directions,int reliable,int reliableCells){
        this.points=points;this.cells=cells;this.positions=positions;this.directions=directions;
        this.reliable=reliable;this.reliableCells=reliableCells;
        boolean sufficient=points>=36&&cells>=8&&positions>=2;
        boolean strong=points>=72&&cells>=12&&positions>=3&&directions>=3
                &&reliable>=72&&reliableCells>=12;
        quality=strong?"gut":sufficient?"ausreichend":"unzureichend";
        if(points<72)deficit=Deficit.LANDMARKS;
        else if(cells<12)deficit=Deficit.SPREAD;
        else if(positions<3)deficit=Deficit.POSITIONS;
        else if(directions<3)deficit=Deficit.DIRECTIONS;
        else if(!strong)deficit=Deficit.PROVENANCE;
        else deficit=Deficit.NONE;
    }
    // A weak assessment can prioritize only its immediate location and
    // only while fresh. It is not proof of metric accuracy.
    static final long PRIORITY_AGE_MS=10000;
    boolean prioritize(long now,long assessedAt,boolean sameCell,float[] assessed,float[] current){
        return deficit!=Deficit.NONE&&assessedAt>=0&&now>=assessedAt
                &&now-assessedAt<=PRIORITY_AGE_MS&&sameCell
                &&!LocalReferenceCameraGuide.qualityRefreshNeeded(assessed,current);
    }
    String report(){return "Spatial AI · Lokale Abdeckung (4 m Umkreis): "+quality+
        " · Merkmale "+points+" / davon verlässlich "+reliable+" · Raumzellen "+cells+
        " / davon verlässlich "+reliableCells+" · Positionen "+positions+" · Richtungen "+directions+
        " · Bedarf "+deficit.name()+" (keine absolute Genauigkeitsprüfung)";}
}
