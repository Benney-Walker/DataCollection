package com.bynexlabs.datacollection;

/** The member sheet's columns, in the sheet's order: the name used in JSON, and the column in the members table. */
enum MemberField {
    TITLE("title", "title"),
    FIRST_NAME("firstName", "first_name", "First Name"),
    MIDDLE_NAME("middleName", "middle_name"),
    LAST_NAME("lastName", "last_name", "Last Name"),
    GENDER("gender", "gender", "Gender"),
    DATE_OF_BIRTH("dateOfBirth", "date_of_birth", "Date of Birth"),
    PLACE_OF_BIRTH("placeOfBirth", "place_of_birth"),
    PHONE("phone", "phone"),
    EMAIL("email", "email"),
    MEMBER_TYPE("memberType", "member_type", "Member Type"),
    MARITAL_STATUS("maritalStatus", "marital_status"),
    ADDRESS("address", "address_line_1"),
    GPS_ADDRESS("gpsAddress", "gps_address"),
    HOMETOWN("hometown", "hometown"),
    STREET_NAME("streetName", "street_name"),
    CITY("city", "city"),
    HOLY_GHOST_BAPTISM("holyGhostBaptism", "holy_ghost_baptism"),
    HOLY_SPIRIT_BAPTISM_DATE("holySpiritBaptismDate", "holy_spirit_baptism_date"),
    WATER_BAPTISM("waterBaptism", "water_baptism"),
    BAPTISM_DATE("baptismDate", "baptism_date"),
    CONVERSION_DATE("conversionDate", "conversion_date"),
    JOINED_DATE("joinedDate", "joined_date"),
    BAPTISM_PLACE("baptismPlace", "baptism_place"),
    BAPTISM_MINISTER("baptismMinister", "baptism_minister"),
    BAPTISM_MINISTER_CHURCH("baptismMinisterChurch", "baptism_minister_church"),
    COMMUNICANT("communicant", "communicant"),
    OCCUPATION("occupation", "occupation"),
    EDUCATION("education", "level_of_education"),
    DEDICATED("dedicated", "dedicated"),
    DEDICATION_DATE("dedicationDate", "dedication_date"),
    DEDICATION_MINISTER("dedicationMinister", "dedication_minister"),
    DEDICATION_CHURCH("dedicationChurch", "dedication_church");

    final String json;
    final String column;
    /** The name to show when it is missing, or null when it may be left out. */
    final String requiredLabel;

    MemberField(String json, String column) {
        this(json, column, null);
    }

    MemberField(String json, String column, String requiredLabel) {
        this.json = json;
        this.column = column;
        this.requiredLabel = requiredLabel;
    }

    /** Typed in freely, so it is saved in all caps. The rest are dropdown choices, dates, a phone number or an email. */
    boolean isFreeText() {
        return switch (this) {
            case TITLE, GENDER, MEMBER_TYPE, MARITAL_STATUS, HOLY_GHOST_BAPTISM, WATER_BAPTISM, COMMUNICANT, DEDICATED, PHONE, EMAIL -> false;
            default -> !isDate();
        };
    }

    boolean isDate() {
        return this == DATE_OF_BIRTH || json.endsWith("Date");
    }
}
