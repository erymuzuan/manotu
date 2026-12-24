using Gimano.Core.Domain;
using Microsoft.EntityFrameworkCore;

namespace Gimano.Core.Data;

/// <summary>
/// Filters on a place's tags that PostgreSQL runs. <see cref="Place.Tags"/> is a jsonb column, so <c>ContainsKey</c> and the
/// indexer compile inside a query but fail when it runs. Use these instead; PlaceTagQueriesTests checks that they translate.
/// </summary>
public static class PlaceTagQueries
{
    /// <summary>Leaves out places a maintainer marked as closed.</summary>
    public static IQueryable<Place> NotClosed(this IQueryable<Place> places) =>
        places.Where(p => !EF.Functions.JsonContains(p.Tags, """{"manotu:closed":"yes"}"""));

    /// <summary>Places whose name, brand, address, town, administrative area or former name matches an ILIKE pattern.</summary>
    public static IQueryable<Place> MatchingText(this IQueryable<Place> places, string pattern) =>
        places.Where(p => EF.Functions.ILike(p.Name, pattern) || (p.Brand != null && EF.Functions.ILike(p.Brand, pattern))
            || EF.Functions.ILike(p.Address, pattern)
            || EF.Functions.ILike(TagText(p.Tags, "manotu:locality")!, pattern)
            || EF.Functions.ILike(TagText(p.Tags, "manotu:admin_names")!, pattern)
            || EF.Functions.ILike(TagText(p.Tags, "old_name")!, pattern));

    /// <summary>A tag's text inside a query; NULL (no match) when the place doesn't have it. PostgreSQL's jsonb_extract_path_text.</summary>
    public static string? TagText(Dictionary<string, string> tags, string key) =>
        throw new InvalidOperationException("Only for use inside a database query.");

    internal static void Map(ModelBuilder b)
    {
        var f = b.HasDbFunction(typeof(PlaceTagQueries).GetMethod(nameof(TagText))!).HasName("jsonb_extract_path_text").IsBuiltIn();
        f.HasParameter("tags").HasStoreType("jsonb");
    }
}
