/* tslint:disable */
/* eslint-disable */

export interface CatchBean {
    id: string;
    speciesId?: string;
    otherSpecies?: string;
    size?: number;
    automaticMeasure?: number;
    weight?: number;
    quantity: number;
    lotMinSize?: number;
    lotMaxSize?: number;
    keep: boolean;
    releasedStateId?: string;
    techniqueId: string;
    description?: string;
    caughtAt?: string;
    caughtOn?: Date;
    sampleId?: string;
    latitude?: number;
    longitude?: number;
    hasPicture: boolean;
    pictureOrders: number[];
    hasMeasurementPicture: boolean;
    tripId?: string;
    editedSpeciesId?: string;
    editedSize?: number;
    editedWeight?: number;
    excludeFromExport: boolean;
    certainty?: IdentificationCertainty;
    validatedBy?: string;
    validatedAt?: Date;
}

export interface TripBean {
    id: string;
    createdOn?: Date;
    mode: TripMode;
    type: TripType;
    name: string;
    waterEntityId: string;
    speciesIds: string[];
    otherSpecies: string;
    allSpecies: boolean;
    date: Date;
    startedAt: string;
    endDate?: Date;
    finishedAt: string;
    pauses?: TripPauseBean[];
    pauseMinutes?: number;
    weatherId?: string;
    catchs: CatchBean[];
    techniqueIds: string[];
    beginLatitude?: number;
    beginLongitude?: number;
    endLatitude?: number;
    endLongitude?: number;
    riverSectionId?: string;
    snappedLatitude?: number;
    snappedLongitude?: number;
    hydroValidation?: string;
    source: DeviceType;
    frontendVersion?: string;
    saveDelayMarker?: Date;
    runningDraftId?: string;
    modifiableUntil?: Date;
    deletableUntil?: Date;
}

export interface TripLight {
    id: string;
    name: string;
    waterEntityId: string;
    date: Date;
    endDate: Date;
    durationInSeconds: number;
    fishingDurationInSeconds: number;
    catchsCount: number;
    modifiable: boolean;
    deletable: boolean;
}

export interface RunningTripDraft {
    draftId: string;
    content: { [index: string]: any };
}

export interface TripSettings {
    maxPlausibleTripDays: number;
}

export interface SpeciesWithAlias {
    id: string;
    name: string;
    builtIn: boolean;
    mandatorySize: boolean;
    scientificName?: string;
    mandatoryReport: boolean;
    reportLink?: string;
    archived: boolean;
    alias?: string;
    present: boolean;
    authorizedSample: boolean;
    minSize: number;
    maxSize: number;
    meshSize?: number;
}

export interface WaterEntity extends Serializable {
    id: string;
    name: string;
    exportAs: string;
    waterEntityCode: string;
    kind: WaterEntityKind;
    nature: string;
    altitudeMoyenne: number;
    bdtopoCleabs: string;
    geom: string;
    latitude: number;
    longitude: number;
    department: string;
}

export interface ReleasedFishState extends Serializable {
    id: string;
    name: string;
    exportAs: string;
}

export interface Species extends Serializable {
    id: string;
    name: string;
    exportAs: string;
    builtIn: boolean;
    mandatorySize: boolean;
    codeEspece: string;
    codeTaxonSandre: number;
    codeTaxref: number;
    scientificName: string;
    mandatoryReport: boolean;
    reportLink: string;
    archived: boolean;
}

export interface Technique extends Serializable {
    id: string;
    name: string;
    exportAs: string;
    builtIn: boolean;
    archived: boolean;
}

export interface Weather extends Serializable {
    id: string;
    name: string;
    exportAs: string;
}

export interface Editorial extends Serializable {
    id: string;
    name: string;
    content: string;
    link: string;
}

export interface SampleType extends Serializable {
    id: string;
    name: string;
    exportAs: string;
}

export interface DocumentationLight {
    id: string;
    naturalId: string;
    name: string;
    url: string;
}

export interface NewsBean {
    id: string;
    name: string;
    content: string;
    datePublicationDebut: Date;
    datePublicationFin: Date;
    dateNotificationSent: Date;
    miniatureId: string;
    isNational: boolean;
    departmentCodes: string[];
}

export interface UserSettings {
    promptWeight: boolean;
    promptSamples: boolean;
}

export interface UpdatePasswordBean {
    currentPassword: string;
    newPassword: string;
}

export interface RegistrationStatus {
    enabled: boolean;
}

export interface NewsletterSubscriptionRequest {
    email: string;
    departmentCode: string;
    consent: boolean;
}

export interface KeyFigures {
    tripsCount: number;
    catchsCount: number;
    picturesCount: number;
    titleText: string;
    contributeText: string;
    computedOn: Date;
}

export interface Feedback {
    id: string;
    category: string;
    module?: string;
    source?: string;
    userId?: string;
    email?: string;
    description?: string;
    screenshot?: string;
    browser?: string;
    os?: string;
    platform?: string;
    screenResolution?: string;
    devicePixelRatio?: string;
    displaySize?: string;
    locale?: string;
    frontendVersion?: string;
    backendVersion?: string;
    date?: Date;
    location?: string;
    locationTitle?: string;
    device?: string;
}

export interface Dashboard {
    caughtSpeciesCount: { [index: string]: number };
    caughtSpeciesDistribution: { [index: string]: number };
    caughtAndReleasedSpeciesDistribution: { [index: string]: number };
    latestTripsCatchs: DashboardLastTrip[];
    averageCatchsPerTrip?: number;
    topBySize: { [index: string]: CatchBean[] };
    topByWeight: { [index: string]: CatchBean[] };
    speciesAliases: { [index: string]: string[] };
    orderedMonths: Month[];
    monthlySizes: { [index: string]: { [P in Month]?: number } };
    monthlySizesPerMaillage: { [index: string]: { [P in Month]?: { [P in Maillage]?: { [index: string]: number } } } };
    monthlyCatchsCount: { [P in Month]?: number };
    monthlyCatchsCountPerSpecies: { [index: string]: { [P in Month]?: number } };
    picturesPerTrip: PicturePerTripBean[];
}

export interface GlobalDashboard {
    caughtSpeciesCount: { [index: string]: number };
    caughtSpeciesDistribution: { [index: string]: number };
    caughtAndReleasedSpeciesDistribution: { [index: string]: number };
    speciesAliases: { [index: string]: string[] };
    orderedMonths: Month[];
    monthlySizes: { [index: string]: { [P in Month]?: number } };
    monthlySizesPerMaillage: { [index: string]: { [P in Month]?: { [P in Maillage]?: { [index: string]: number } } } };
    computedOn: Date;
}

export interface EvolutionMetricsForWaterEntity {
    evolutionPerMonthAndSpecie: { [index: string]: EvolutionMetricForSpecieAndMonth[] };
}

export interface AnglerEffortStatistics {
    monthlyEffort: { [P in Month]?: MonthlyEffort };
    totalHours: number;
    hoursPerTechnique: { [index: string]: number };
    cpueMinCatches: number;
    cpuePerSpecies: SpeciesCpue[];
    sectorMinAnglers: number;
    sectorContribution?: SectorContribution;
}

export interface PersonalStatistics {
    from: Date;
    to: Date;
    dailyActivity: DailyActivity[];
    tripsPerMoment: { [P in DayMoment]?: number };
    catchesPerSpecies: { [index: string]: number };
    completeTripsCount: number;
    catchesWithPictureCount: number;
    tripsEnteredWithinADayCount: number;
    waterEntities: FrequentedWaterEntity[];
}

export interface LicenceFromClientBean {
    name: string;
    expirationDate: Date;
    type: LicenceType;
    content: string;
}

export interface LicenceResponseBean {
    id: string;
    name: string;
    userId: string;
    expirationDate: Date;
    type: LicenceType;
}

export interface CatchMarker {
    id?: string;
    date: Date;
    tripId: string;
    tripName: string;
    specieName?: string;
    waterEntityName: string;
    latitude: number;
    longitude: number;
    tripLatitude?: number;
    tripLongitude?: number;
    size: number;
    weight: number;
    maillage?: Maillage;
    hasValidCoordinates: boolean;
}

export interface NearbyWaterEntity {
    waterEntityId: string;
    name: string;
    kind: string;
    distanceM: number;
    closestPoint: GeoPoint;
    commune?: string;
    codePostal?: string;
    persistent?: boolean;
}

export interface GeoPoint {
    lat: number;
    lng: number;
}

export interface WaterEntitySearchResult {
    waterEntityId: string;
    name: string;
    kind: string;
    centroid: GeoPoint;
    commune?: string;
    codePostal?: string;
    department?: string;
    departments: string[];
}

export interface WaterEntityAttribution {
    waterEntityId: string;
    name: string;
    kind: string;
    distanceM: number;
    closestPoint: GeoPoint;
    riverSectionId?: string;
    persistent?: boolean;
}

export interface AttributionResponse {
    proposal?: WaterEntityAttribution;
    alternatives: WaterEntityAttribution[];
}

export interface CommuneResult {
    insee: string;
    name: string;
    centroid: GeoPoint;
}

export interface BadgeBean {
    id: string;
    code: string;
    category: string;
    name: string;
    description: string;
    icon: string;
    ruleType: string;
    tier: number;
    annualReset: boolean;
    unlocked: boolean;
    unlockId: string;
    unlockedAt: Date;
    context: any;
    competitionId: string;
    competitionName: string;
    competitionDate: Date;
}

export interface BadgeSouvenirBean {
    unlockId: string;
    catches: SouvenirCatchBean[];
    trips: SouvenirTripBean[];
}

export interface TripPauseBean {
    begin: string;
    end: string;
}

export interface Serializable {
}

export interface DashboardLastTrip {
    tripId: string;
    day: Date;
    catchsCount: number;
}

export interface PicturePerTripBean {
    tripDate: Date;
    tripId: string;
    tripName: string;
    tripWaterEntityName: string;
    pictureURLs: string[];
}

export interface EvolutionMetricForSpecieAndMonth {
    monthYear: string;
    tripsCount: number;
    keptCatchesCount: number;
    totalCatchesCount: number;
}

export interface MonthlyEffort {
    tripsCount: number;
    hours: number;
}

export interface SpeciesCpue {
    speciesId: string;
    catchesCount: number;
    catchesPerHour?: number;
}

export interface SectorContribution {
    anglersCount: number;
    myTripsCount: number;
    totalTripsCount: number;
    myCatchesCount: number;
    totalCatchesCount: number;
}

export interface DailyActivity {
    day: Date;
    tripsCount: number;
    catchesCount: number;
}

export interface FrequentedWaterEntity {
    id: string;
    name: string;
    tripsCount: number;
    sparselyDocumented: boolean;
}

export interface SouvenirCatchBean {
    id: string;
    tripId: string;
    speciesName: string;
    size: number;
    weight: number;
    quantity: number;
    caughtAt: Date;
    hasPicture: boolean;
    latitude: number;
    longitude: number;
}

export interface SouvenirTripBean {
    id: string;
    beginTimestamp: Date;
    endTimestamp: Date;
    waterEntityName: string;
    waterEntityKind: string;
    waterEntityAltitude: number;
    waterEntityLatitude: number;
    waterEntityLongitude: number;
    commune: string;
    department: string;
    departmentName: string;
    beginLatitude: number;
    beginLongitude: number;
    endLatitude: number;
    endLongitude: number;
    catchPositions: GeoPoint[];
}

export type IdentificationCertainty = "CERTAIN" | "PROBABLE" | "UNCERTAIN";

export type TripMode = "Live" | "Afterwards";

export type TripType = "Border" | "Craft";

export type DeviceType = "web" | "application";

export type WaterEntityKind = "STILL" | "FLOWING";

export type Month = "JANUARY" | "FEBRUARY" | "MARCH" | "APRIL" | "MAY" | "JUNE" | "JULY" | "AUGUST" | "SEPTEMBER" | "OCTOBER" | "NOVEMBER" | "DECEMBER";

export type Maillage = "MAILLEE" | "NON_MAILLEE" | "NON_DEFINI";

export type DayMoment = "DAWN" | "MORNING" | "AFTERNOON" | "EVENING";

export type LicenceType = "PDF" | "JPEG" | "PNG";
