package de.feldaufmass.pro;

import java.util.*;

/** Longitudinal utility geometry in metres along a single route. */
final class StationedUtility {
 static final class Span {
  final double from,to;
  Span(double from,double to){
   if(!Double.isFinite(from)||!Double.isFinite(to)||from<0||to<=from)
    throw new IllegalArgumentException("Ungültiger Stationsbereich");
   this.from=from;this.to=to;
  }
 }
 static final class Connection {
  final String id,catalogId,name;
  final double station;
  Connection(String id,String catalogId,String name,double station){
   this.id=required(id);this.catalogId=required(catalogId);this.name=required(name);
   if(!Double.isFinite(station)||station<0)throw new IllegalArgumentException("Ungültige Station");
   this.station=station;
  }
 }
 final String id,name,group;
 enum Status { NEUVERLEGUNG, BESTAND, RUECKBAU, AUSSER_BETRIEB }
 final boolean cable;
 final Status status;
 final UtilityProtection protection;
 final FreeUtilityGeometry freeGeometry;
 final List<Span> spans;
 final List<Connection> connections;
 StationedUtility(String id,String name,boolean cable,String group,List<Span> spans,List<Connection> connections){
  this(id,name,cable,group,spans,connections,Status.NEUVERLEGUNG,UtilityProtection.defaults(cable,group,true));
 }
 StationedUtility(String id,String name,boolean cable,String group,List<Span> spans,List<Connection> connections,Status status,UtilityProtection protection){
  this(id,name,cable,group,spans,connections,status,protection,null);
 }
 StationedUtility(String id,String name,boolean cable,String group,List<Span> spans,List<Connection> connections,Status status,UtilityProtection protection,FreeUtilityGeometry freeGeometry){
  this.freeGeometry=freeGeometry;
  this.id=required(id);this.name=required(name);this.cable=cable;this.group=required(group);
  this.status=Objects.requireNonNull(status);this.protection=Objects.requireNonNull(protection);
  List<Span> ordered=new ArrayList<>(spans);
  ordered.sort(Comparator.comparingDouble(s->s.from));
  if(ordered.isEmpty()&&freeGeometry==null)throw new IllegalArgumentException("Leitung ohne Stationsbereich");
  for(int i=1;i<ordered.size();i++)if(ordered.get(i-1).to>=ordered.get(i).from)
   throw new IllegalArgumentException("Überlappende oder angrenzende Leitungsbereiche");
  if(freeGeometry!=null&&!ordered.isEmpty())throw new IllegalArgumentException("Freie Geometrie und Trassenstationierung nicht mischen");
  this.spans=Collections.unmodifiableList(ordered);
  Set<String> ids=new HashSet<>();
  List<Connection> parts=new ArrayList<>(connections);
  for(Connection c:parts)if(!ids.add(c.id)||!contains(c.station))
   throw new IllegalArgumentException("Verbindung außerhalb der Leitung oder doppelte ID");
  parts.sort(Comparator.comparingDouble(c->c.station));
  this.connections=Collections.unmodifiableList(parts);
 }
 /** Create a longitudinal counterpart for a new object placed in a measured profile. */
 static StationedUtility forProfile(String id,String name,boolean cable,String group,double from,double to){
  return new StationedUtility(id,name,cable,group,Collections.singletonList(new Span(from,to)),Collections.emptyList());
 }
 private static String required(String value){if(value==null||value.trim().isEmpty())throw new IllegalArgumentException("Bezeichnung fehlt");return value.trim();}
 boolean contains(double station){if(freeGeometry!=null)return Double.isFinite(freeGeometry.length())&&station>=0&&station<=freeGeometry.length();for(Span s:spans)if(station>=s.from&&station<=s.to)return true;return false;}
 double length(){if(freeGeometry!=null)return freeGeometry.length();double total=0;for(Span s:spans)total+=s.to-s.from;return total;}
 StationedUtility withConnection(Connection c){
  List<Connection> next=new ArrayList<>(connections);next.add(c);
  return new StationedUtility(id,name,cable,group,spans,next,status,protection,freeGeometry);
 }
 StationedUtility interrupt(double from,double to){
  if(freeGeometry!=null)throw new IllegalArgumentException("Freie Leitung zuerst geometrisch teilen");
  Span gap=new Span(from,to);
  List<Span> next=new ArrayList<>();boolean changed=false;
  for(Span s:spans){
   if(gap.to<=s.from||gap.from>=s.to){next.add(s);continue;}
   changed=true;
   if(gap.from>s.from)next.add(new Span(s.from,gap.from));
   if(gap.to<s.to)next.add(new Span(gap.to,s.to));
  }
  if(!changed)throw new IllegalArgumentException("Unterbrechung außerhalb der Leitung");
  // Existing joints in the gap must be explicitly removed or moved first.
  return new StationedUtility(id,name,cable,group,next,connections,status,protection);
 }
 StationedUtility withStatus(Status next){
  return new StationedUtility(id,name,cable,group,spans,connections,next,UtilityProtection.defaults(cable,group,next==Status.NEUVERLEGUNG),freeGeometry);
 }
 StationedUtility withProtection(UtilityProtection next){
  return new StationedUtility(id,name,cable,group,spans,connections,status,next,freeGeometry);
 }
 StationedUtility withFreeGeometry(FreeUtilityGeometry geometry){
  return new StationedUtility(id,name,cable,group,Collections.emptyList(),connections,status,protection,Objects.requireNonNull(geometry));
 }
 double newInstallationLength(){return status==Status.NEUVERLEGUNG?length():0;}
 static final class ProfileInterval {
  final double from,to;
  final List<String> utilityIds;
  ProfileInterval(double from,double to,List<String> ids){this.from=from;this.to=to;utilityIds=Collections.unmodifiableList(new ArrayList<>(ids));}
 }
 static List<ProfileInterval> profiles(double from,double to,List<StationedUtility> utilities){
  new Span(from,to);
  SortedSet<Double> cuts=new TreeSet<>();cuts.add(from);cuts.add(to);
  Set<String> ids=new HashSet<>();
  for(StationedUtility u:utilities){
   if(!ids.add(u.id))throw new IllegalArgumentException("Doppelte Leitungs-ID");
   for(Span s:u.spans){if(s.from>from&&s.from<to)cuts.add(s.from);if(s.to>from&&s.to<to)cuts.add(s.to);}
  }
  List<ProfileInterval> result=new ArrayList<>();
  Double previous=null;
  for(double cut:cuts){
   if(previous!=null){
    double mid=previous+(cut-previous)/2;
    List<String> active=new ArrayList<>();
    for(StationedUtility u:utilities)if(u.freeGeometry==null&&u.contains(mid))active.add(u.id);
    result.add(new ProfileInterval(previous,cut,active));
   }
   previous=cut;
  }
  return Collections.unmodifiableList(result);
 }
}
