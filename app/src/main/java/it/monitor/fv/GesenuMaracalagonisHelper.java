package it.monitor.fv;

import java.util.Calendar;

public class GesenuMaracalagonisHelper {
    public static final int ZONA_URBANA = 0;
    public static final int ZONA_MARINA = 1;

    public static String getRitiroGiorno(int dayOfWeek, int weekOfYear, int zona) {
        if (zona == ZONA_MARINA) {
            switch (dayOfWeek) {
                case Calendar.MONDAY:
                    return "Secco residuo";
                case Calendar.WEDNESDAY:
                    return (weekOfYear % 2 == 0) ? "Vetro (sett. pari)" : "Nessun ritiro";
                case Calendar.THURSDAY:
                    return "Plastica e lattine";
                case Calendar.FRIDAY:
                    return "Carta e cartone";
                case Calendar.TUESDAY:
                case Calendar.SATURDAY:
                case Calendar.SUNDAY:
                default:
                    return "Nessun ritiro";
            }
        } else {
            switch (dayOfWeek) {
                case Calendar.MONDAY:
                    return "Secco residuo";
                case Calendar.TUESDAY:
                    return "Umido";
                case Calendar.WEDNESDAY:
                    return "Vetro";
                case Calendar.THURSDAY:
                    return "Plastica e lattine";
                case Calendar.FRIDAY:
                    return "Carta e cartone";
                case Calendar.SATURDAY:
                    return "Umido";
                case Calendar.SUNDAY:
                default:
                    return "Nessun ritiro";
            }
        }
    }

    public static String getSintesiConferimento(int zona) {
        Calendar cal = Calendar.getInstance();
        int oggiDow = cal.get(Calendar.DAY_OF_WEEK);
        int oggiWeek = cal.get(Calendar.WEEK_OF_YEAR);
        String oggiFrazione = getRitiroGiorno(oggiDow, oggiWeek, zona);

        cal.add(Calendar.DAY_OF_YEAR, 1);
        int domaniDow = cal.get(Calendar.DAY_OF_WEEK);
        int domaniWeek = cal.get(Calendar.WEEK_OF_YEAR);
        String domaniFrazione = getRitiroGiorno(domaniDow, domaniWeek, zona);

        String zLbl = (zona == ZONA_MARINA) ? "Marina" : "Urbana";
        return "GESENU Maracalagonis (" + zLbl + ") • Oggi: " + oggiFrazione + " | Stasera per domani: " + domaniFrazione;
    }
}