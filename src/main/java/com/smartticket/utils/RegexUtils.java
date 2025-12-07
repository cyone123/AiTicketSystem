package com.smartticket.utils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class RegexUtils {
    public static final String passwordPattern = "^(?=.*\\d)(?=.*[a-z])[a-zA-Z0-9]{8,10}";

    public static boolean match(String strToMatch){
        Pattern pattern = Pattern.compile(passwordPattern);
        Matcher matcher = pattern.matcher(strToMatch);
        return matcher.matches();
    }
}
